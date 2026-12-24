package com.neonmusic.audio;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.MP3Decoder;
import javazoom.jl.decoder.OutputBuffer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Pure-Java low-latency MP3 audio engine powered by JLayer (LibGDX fork) + JavaSound SourceDataLine.
 * Features:
 * - Progressive background download (playback starts immediately while rest of MP3 downloads)
 * - Millisecond-accurate hardware-synced playback position (essential for 3D LRC lyrics!)
 * - Instant seeking by MP3 frame headers
 * - Click-free software volume ramping
 * - Real-time 16-band visualizer & beat energy meter
 */
public class Mp3AudioEngine {
	private static final int BAND_COUNT = 16;

	private final AtomicInteger sessionCounter = new AtomicInteger(0);
	private final AtomicBoolean paused = new AtomicBoolean(false);
	private final AtomicBoolean pauseRequested = new AtomicBoolean(false);
	private final AtomicBoolean playing = new AtomicBoolean(false);
	private final AtomicBoolean buffering = new AtomicBoolean(false);
	private final AtomicBoolean seeking = new AtomicBoolean(false);
	private final AtomicLong seekRequestMs = new AtomicLong(-1L);

	private volatile float targetVolume = 0.65f;
	private volatile float currentGain = 0.65f;
	private volatile float externalGainScale = 1.0f; // Used by sleep timer smooth fade-out
	private volatile float bassBoost = 0.0f; // 0.0 .. 1.0 warm low-shelf boost
	private volatile float eqLowGain = 1.0f;
	private volatile float eqMidGain = 1.0f;
	private volatile float eqHighGain = 1.0f;
	private volatile float playbackRate = 1.0f; // 0.75 .. 1.35 (Slowed / Nightcore tape pitch+speed!)
	private volatile float reverbWet = 0.0f;
	private volatile float reverbFeedback = 0.0f;
	private volatile float reverbDamping = 0.26f;
	private volatile boolean spatial8dEnabled = false;
	private volatile boolean autoNormalize = false; // Real-time RMS Auto-Gain Control (AGC)
	private volatile float agcGain = 1.0f;
	private volatile long loopStartMs = -1L;
	private volatile long loopEndMs = -1L;
	private volatile double clockAnchorMs = 0.0;
	private volatile float clockAnchorRate = 1.0f;
	private volatile String playingTrackId = "";
	private volatile long durationMs = 0L;
	private volatile long decodedBaseMs = 0L;
	private volatile long lineStartFramePos = 0L;
	private volatile int activeSampleRate = 44100;
	private volatile long lastMeasuredPosMs = 0L;
	private volatile long lastMeasuredNano = 0L;
	private volatile SourceDataLine activeLine = null;
	private volatile Thread playbackThread = null;
	private volatile ProgressiveBuffer activeBuffer = null;

	// Precomputed Goertzel log-spaced frequency bins (55Hz .. 11kHz at 44.1kHz) for real audio spectrum!
	private static final double[] BAND_FREQS_HZ = {
		55, 82, 120, 175, 250, 360, 520, 740,
		1050, 1500, 2150, 3100, 4400, 6200, 8600, 11200
	};
	private final float[] monoRing = new float[512];
	private int monoRingIdx = 0;

	// Real-time audio analysis for HUD visualizer, live BPM & 3D lyrics beat pulse
	private final float[] visualizerBands = new float[BAND_COUNT];
	private final BpmTracker bpmTracker = new BpmTracker();
	private volatile float audioLevel = 0.0f;
	private volatile float beatEnergy = 0.0f;

	private volatile Runnable onTrackFinished;
	private volatile java.util.function.Consumer<String> onError;

	public void setOnTrackFinished(Runnable onTrackFinished) {
		this.onTrackFinished = onTrackFinished;
	}

	public void setOnError(java.util.function.Consumer<String> onError) {
		this.onError = onError;
	}

	public void setVolume(float volume) {
		this.targetVolume = Math.max(0.0f, Math.min(1.0f, volume));
	}

	public float getVolume() {
		return targetVolume;
	}

	public void setBassBoost(float boost) {
		this.bassBoost = Math.max(0.0f, Math.min(1.0f, boost));
	}

	public float getBassBoost() {
		return bassBoost;
	}

	public void setEqGains(float low, float mid, float high) {
		this.eqLowGain = Math.max(0.25f, Math.min(2.2f, low));
		this.eqMidGain = Math.max(0.25f, Math.min(2.2f, mid));
		this.eqHighGain = Math.max(0.25f, Math.min(2.2f, high));
	}

	public void setPlaybackRate(float rate) {
		float clamped = Math.max(0.75f, Math.min(1.35f, Float.isNaN(rate) ? 1.0f : rate));
		SourceDataLine line = activeLine;
		if (line != null && line.isOpen() && Math.abs(clamped - playbackRate) > 0.001f) {
			int sr = Math.max(8000, activeSampleRate);
			long curFrames = line.getLongFramePosition();
			long played = Math.max(0L, curFrames - lineStartFramePos);
			clockAnchorMs += (played * 1000.0 * clockAnchorRate) / sr;
			lineStartFramePos = curFrames;
			clockAnchorRate = clamped;
			lastMeasuredNano = 0L;
		} else {
			clockAnchorRate = clamped;
		}
		this.playbackRate = clamped;
	}

	public float getPlaybackRate() {
		return playbackRate;
	}

	public void setReverb(float wet, float feedback, float damping) {
		this.reverbWet = Math.max(0.0f, Math.min(0.65f, Float.isNaN(wet) ? 0.0f : wet));
		this.reverbFeedback = Math.max(0.0f, Math.min(0.86f, Float.isNaN(feedback) ? 0.0f : feedback));
		this.reverbDamping = Math.max(0.05f, Math.min(0.65f, Float.isNaN(damping) ? 0.26f : damping));
	}

	public boolean isReverbActive() {
		return reverbWet > 0.005f;
	}

	public void setSpatial8d(boolean enabled) {
		this.spatial8dEnabled = enabled;
	}

	public boolean isSpatial8dEnabled() {
		return spatial8dEnabled;
	}

	public void setAutoNormalize(boolean enabled) {
		this.autoNormalize = enabled;
		if (!enabled) {
			this.agcGain = 1.0f;
		}
	}

	public boolean isAutoNormalizeEnabled() {
		return autoNormalize;
	}

	public float getCurrentAgcGain() {
		return autoNormalize ? agcGain : 1.0f;
	}

	public void setLoopStartMs(long ms) {
		long clamped = Math.max(0L, ms);
		this.loopStartMs = clamped;
		if (this.loopEndMs >= 0L && this.loopEndMs <= clamped + 1000L) {
			this.loopEndMs = -1L;
		}
	}

	public boolean setLoopEndMs(long ms) {
		long a = this.loopStartMs;
		if (a < 0L || ms < a + 1000L) {
			return false;
		}
		this.loopEndMs = ms;
		return true;
	}

	public void clearLoop() {
		this.loopStartMs = -1L;
		this.loopEndMs = -1L;
	}

	public long getLoopStartMs() {
		return loopStartMs;
	}

	public long getLoopEndMs() {
		return loopEndMs;
	}

	public boolean isLoopActive() {
		long a = loopStartMs;
		long b = loopEndMs;
		return a >= 0L && b >= a + 1000L;
	}

	public boolean isPlaying() {
		return playing.get() && !paused.get() && !pauseRequested.get();
	}

	public boolean isPaused() {
		return playing.get() && (paused.get() || pauseRequested.get());
	}

	public void setExternalGainScale(float scale) {
		this.externalGainScale = Math.max(0.0f, Math.min(1.0f, scale));
	}

	public boolean isActive() {
		return playing.get();
	}

	public boolean isBuffering() {
		return buffering.get();
	}

	public String getPlayingTrackId() {
		return playing.get() ? playingTrackId : "";
	}

	public long getDurationMs() {
		return durationMs;
	}

	public float getAudioLevel() {
		return isPlaying() ? audioLevel : 0.0f;
	}

	public float getBeatEnergy() {
		return isPlaying() ? beatEnergy : 0.0f;
	}

	public int getEstimatedBpm() {
		return isPlaying() ? bpmTracker.getBpm() : 0;
	}

	public float[] getVisualizerBandsSnapshot() {
		float[] copy = new float[BAND_COUNT];
		if (!isPlaying()) {
			return copy;
		}
		synchronized (visualizerBands) {
			System.arraycopy(visualizerBands, 0, copy, 0, BAND_COUNT);
		}
		return copy;
	}

	/**
	 * Returns drift-free, render-rate interpolated hardware audio clock position in milliseconds.
	 * Uses SourceDataLine.getLongFramePosition() directly and converges bidirectionally so lag spikes
	 * or pause/resume cycles can NEVER cause lyrics to desync!
	 */
	public long getPositionMs() {
		if (!playing.get() || buffering.get()) {
			return 0L;
		}
		long pendingSeek = seekRequestMs.get();
		if (pendingSeek >= 0L) {
			return pendingSeek;
		}
		if (seeking.get() || paused.get()) {
			return lastMeasuredPosMs;
		}
		SourceDataLine line = activeLine;
		if (line == null || !line.isOpen()) {
			return lastMeasuredPosMs;
		}
		int sr = activeSampleRate;
		if (sr <= 0) sr = 44100;

		long playedFrames = Math.max(0L, line.getLongFramePosition() - lineStartFramePos);
		long hwPos = Math.round(clockAnchorMs + (playedFrames * 1000.0 * clockAnchorRate) / sr);

		long now = System.nanoTime();
		long prev = lastMeasuredPosMs;
		long prevNano = lastMeasuredNano;
		long smoothed;
		if (prevNano == 0L || Math.abs(hwPos - prev) > 90L) {
			smoothed = hwPos;
		} else {
			long dtMs = Math.min(45L, Math.max(0L, (now - prevNano) / 1_000_000L));
			long predicted = prev + Math.round(dtMs * clockAnchorRate);
			// Bidirectional lock to hardware soundcard clock (tracks Slowed/Nightcore rate accurately!)
			smoothed = predicted + (hwPos - predicted) / 3L;
		}
		lastMeasuredPosMs = smoothed;
		lastMeasuredNano = now;

		if (durationMs > 0L) {
			smoothed = Math.min(smoothed, durationMs);
		}
		return Math.max(0L, smoothed);
	}

	public void playStream(String trackId, Supplier<InputStream> streamSupplier, long knownDurationMs) {
		final int sessionId = sessionCounter.incrementAndGet();
		stopInternal(true);

		this.playingTrackId = "";
		this.durationMs = Math.max(0L, knownDurationMs);
		this.decodedBaseMs = 0L;
		this.lineStartFramePos = 0L;
		this.lastMeasuredPosMs = 0L;
		this.lastMeasuredNano = 0L;
		this.agcGain = 1.0f;
		this.bpmTracker.reset();
		this.clearLoop();
		this.seekRequestMs.set(-1L);
		this.seeking.set(false);
		this.paused.set(false);
		this.pauseRequested.set(false);
		this.playing.set(true);
		this.buffering.set(true);

		Thread t = new Thread(() -> runSession(sessionId, trackId == null ? "" : trackId, streamSupplier), "NeonMusic-Audio-" + sessionId);
		t.setDaemon(true);
		this.playbackThread = t;
		t.start();
	}

	public void pause() {
		if (playing.get() && !paused.get()) {
			lastMeasuredNano = 0L;
			pauseRequested.set(true);
		}
	}

	public void resume() {
		if (playing.get()) {
			lastMeasuredNano = 0L;
			pauseRequested.set(false);
			paused.set(false);
			SourceDataLine line = activeLine;
			if (line != null && line.isOpen()) {
				line.start();
			}
		}
	}

	public void togglePause() {
		if (paused.get() || pauseRequested.get()) {
			resume();
		} else {
			pause();
		}
	}

	public void seekToMs(long targetMs) {
		if (!playing.get()) return;
		long clamped = Math.max(0L, durationMs > 0 ? Math.min(targetMs, durationMs - 250L) : targetMs);
		seekRequestMs.set(clamped);
	}

	public void stop() {
		sessionCounter.incrementAndGet();
		stopInternal(true);
	}

	private void stopInternal(boolean clearState) {
		ProgressiveBuffer buf = activeBuffer;
		if (buf != null) {
			buf.cancel();
		}
		SourceDataLine line = activeLine;
		if (line != null) {
			try {
				line.stop();
				line.flush();
				line.close();
			} catch (Exception ignored) {
			}
		}
		activeLine = null;
		Thread prev = playbackThread;
		if (prev != null && prev != Thread.currentThread()) {
			prev.interrupt();
		}
		if (clearState) {
			playingTrackId = "";
			playing.set(false);
			paused.set(false);
			pauseRequested.set(false);
			buffering.set(false);
			seeking.set(false);
			clearLoop();
			agcGain = 1.0f;
			bpmTracker.reset();
			lastMeasuredPosMs = 0L;
			lastMeasuredNano = 0L;
			audioLevel = 0.0f;
			beatEnergy = 0.0f;
			synchronized (visualizerBands) {
				Arrays.fill(visualizerBands, 0.0f);
			}
		}
	}

	private void runSession(int sessionId, String trackId, Supplier<InputStream> streamSupplier) {
		ProgressiveBuffer buffer = new ProgressiveBuffer();
		this.activeBuffer = buffer;
		SourceDataLine line = null;

		try {
			InputStream rawStream = streamSupplier.get();
			if (sessionCounter.get() != sessionId) {
				rawStream.close();
				return;
			}
			// Download in a parallel daemon thread so playback starts immediately AND seeking works seamlessly
			Thread dlThread = new Thread(() -> buffer.pumpFrom(rawStream), "NeonMusic-DL-" + sessionId);
			dlThread.setDaemon(true);
			dlThread.start();

			// Wait for initial 48KB (or EOF) before decoding first frame
			buffer.waitForAtLeast(48 * 1024);
			if (sessionCounter.get() != sessionId) return;
			if (buffer.getError() != null) {
				throw buffer.getError();
			}

			long startAtMs = 0L;
			boolean completedNaturally = false;

			while (sessionCounter.get() == sessionId) {
				Bitstream bitstream = new Bitstream(buffer.openReader());
				MP3Decoder decoder = new MP3Decoder();
				OutputBuffer outputBuffer = null;
				boolean needSeekRestart = false;

				try {
					double elapsedMs = 0.0;
					// Fast-skip MP3 frames when seeking without full PCM decode
					if (startAtMs > 0L) {
						while (sessionCounter.get() == sessionId && elapsedMs < startAtMs) {
							Header h = bitstream.readFrame();
							if (h == null) break;
							elapsedMs += h.ms_per_frame();
							bitstream.closeFrame();
						}
					}
					decodedBaseMs = Math.round(elapsedMs);
					clockAnchorMs = decodedBaseMs;
					clockAnchorRate = playbackRate;
					if (line != null && line.isOpen()) {
						lineStartFramePos = line.getLongFramePosition();
					}
					lastMeasuredPosMs = decodedBaseMs;
					lastMeasuredNano = 0L;
					seeking.set(false);

					byte[] pcmBytes = new byte[8192];
					byte[] resampledBytes = new byte[12288];
					double[] resamplePhase = new double[]{0.0};
					short[] prevFrameTail = new short[2];
					float[] smoothBands = new float[BAND_COUNT];
					float prevBassEnergy = 0.0f;
					double bpmTimelineMs = 0.0;
					// 3-band crossover DSP states (L/R) for Bass Boost + 6 EQ Presets + Reverb + 8D Orbit!
					float lpL = 0.0f, lpR = 0.0f;
					float hpL = 0.0f, hpR = 0.0f;
					StereoReverbDsp reverbDsp = null;
					double orbit8dPhase = 0.0;
					float[] pan8dLR = new float[2];
					float[] revOutLR = new float[2];
					// Smooth fade-in after start/seek/resume to prevent speaker pop/click
					float fadeEnv = 0.0f;

					while (sessionCounter.get() == sessionId) {
						long pendingSeek = seekRequestMs.getAndSet(-1L);
						if (pendingSeek >= 0L) {
							seeking.set(true);
							startAtMs = pendingSeek;
							decodedBaseMs = pendingSeek;
							clockAnchorMs = pendingSeek;
							clockAnchorRate = playbackRate;
							lastMeasuredPosMs = pendingSeek;
							lastMeasuredNano = 0L;
							if (line != null && line.isOpen()) {
								line.flush();
								lineStartFramePos = line.getLongFramePosition();
							}
							needSeekRestart = true;
							break;
						}

						if (paused.get()) {
							fadeEnv = 0.0f;
							decayVisualizer(smoothBands);
							try {
								Thread.sleep(20);
							} catch (InterruptedException ie) {
								break;
							}
							continue;
						}

						Header header = bitstream.readFrame();
						if (header == null) {
							if (isLoopActive()) {
								startAtMs = loopStartMs;
								decodedBaseMs = loopStartMs;
								clockAnchorMs = loopStartMs;
								clockAnchorRate = playbackRate;
								lastMeasuredPosMs = loopStartMs;
								lastMeasuredNano = 0L;
								if (line != null && line.isOpen()) {
									line.flush();
									lineStartFramePos = line.getLongFramePosition();
								}
								needSeekRestart = true;
								break;
							}
							completedNaturally = true;
							break;
						}

						int headerChannels = header.mode() == Header.SINGLE_CHANNEL ? 1 : 2;
						if (outputBuffer == null) {
							outputBuffer = new OutputBuffer(headerChannels, false);
							decoder.setOutputBuffer(outputBuffer);
						}

						decoder.decodeFrame(header, bitstream);
						int byteLen = outputBuffer.reset();
						byte[] rawPcm = outputBuffer.getBuffer();
						int sampleRate = decoder.getOutputFrequency();
						int channels = decoder.getOutputChannels();
						bitstream.closeFrame();

						if (byteLen <= 0 || sampleRate <= 0 || channels <= 0) {
							elapsedMs += header.ms_per_frame();

						// Seamless A-B chorus/segment loop trigger
						long loopB = loopEndMs;
						long loopA = loopStartMs;
						if (loopA >= 0L && loopB >= loopA + 1000L && elapsedMs >= loopB && seekRequestMs.get() < 0L) {
							seekRequestMs.set(loopA);
						}
							continue;
						}

						if (line == null) {
							activeSampleRate = sampleRate;
							AudioFormat format = new AudioFormat(
								AudioFormat.Encoding.PCM_SIGNED,
								sampleRate,
								16,
								channels,
								channels * 2,
								sampleRate,
								false
							);
							DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
							line = (SourceDataLine) AudioSystem.getLine(info);
							// ~55ms tight hardware buffer for instant response & accurate lyric sync
							int bufBytes = Math.max(8192, (sampleRate * channels * 2) / 18);
							line.open(format, bufBytes);
							if (sessionCounter.get() != sessionId) {
								line.close();
								line = null;
								return;
							}
							line.start();
							activeLine = line;
							lineStartFramePos = line.getLongFramePosition();
							lastMeasuredPosMs = decodedBaseMs;
							lastMeasuredNano = 0L;
							playingTrackId = trackId;
							buffering.set(false);
						}

						int sampleCount = byteLen / 2;
						if (pcmBytes.length < byteLen) {
							pcmBytes = new byte[byteLen];
						}

						float gain = currentGain;
						float target = targetVolume * externalGainScale;
						float gainStep = (target - gain) / Math.max(1, sampleCount);
						boolean rampingDownToPause = pauseRequested.get();
						float lowG = eqLowGain + bassBoost * 1.15f;
						float midG = eqMidGain;
						float highG = eqHighGain;
						boolean eqActive = (Math.abs(lowG - 1.0f) > 0.01f || Math.abs(midG - 1.0f) > 0.01f || Math.abs(highG - 1.0f) > 0.01f);
						float agcScale = autoNormalize ? agcGain : 1.0f;
						float revWetNow = reverbWet;
						float revFbNow = reverbFeedback;
						float revDampNow = reverbDamping;
						boolean revActive = revWetNow > 0.005f;
						boolean mode8dNow = spatial8dEnabled;
						if (revActive && (reverbDsp == null || reverbDsp.sampleRate != sampleRate)) {
							reverbDsp = new StereoReverbDsp(sampleRate);
						} else if (!revActive && reverbDsp != null) {
							reverbDsp.clear();
						}
						double orbit8dStep = (2.0 * Math.PI * 0.14) / Math.max(8000, sampleRate);
						float lpAlpha = Math.min(0.22f, (float) (2.0 * Math.PI * 210.0 / Math.max(8000, sampleRate)));
						float hpAlpha = Math.min(0.65f, (float) (2.0 * Math.PI * 3100.0 / Math.max(8000, sampleRate)));

						double sumSq = 0.0;
						int frameSamples = sampleCount / Math.max(1, channels);
						for (int f = 0; f < frameSamples; f++) {
							if (rampingDownToPause) {
								fadeEnv = Math.max(0.0f, fadeEnv - 0.0028f);
							} else {
								fadeEnv = Math.min(1.0f, fadeEnv + 0.0022f);
							}

							int idxL = f * channels;
							int loL = rawPcm[idxL * 2] & 0xFF;
							int hiL = rawPcm[idxL * 2 + 1];
							float rawL = ((short) ((hiL << 8) | loL)) / 32768.0f;
							float rawR;
							if (channels >= 2) {
								int idxR = idxL + 1;
								int loR = rawPcm[idxR * 2] & 0xFF;
								int hiR = rawPcm[idxR * 2 + 1];
								rawR = ((short) ((hiR << 8) | loR)) / 32768.0f;
								sumSq += rawL * rawL + rawR * rawR;
							} else {
								rawR = rawL;
								sumSq += rawL * rawL;
							}

							// Real 3-band Low/Mid/High EQ + Bass Boost
							float outL = rawL;
							float outR = rawR;
							if (eqActive) {
								lpL += lpAlpha * (rawL - lpL);
								hpL += hpAlpha * (rawL - hpL);
								float lowL = lpL;
								float highL = rawL - hpL;
								outL = lowL * lowG + (rawL - lowL - highL) * midG + highL * highG;

								lpR += lpAlpha * (rawR - lpR);
								hpR += hpAlpha * (rawR - hpR);
								float lowR = lpR;
								float highR = rawR - hpR;
								outR = lowR * lowG + (rawR - lowR - highR) * midG + highR * highG;
							}

							// RMS Auto-Gain Control (AGC)
							outL *= agcScale;
							outR *= agcScale;

							// 8D Spatial Orbit Audio (smooth 360° headphone rotation)
							if (mode8dNow && channels >= 2) {
								compute8dChannelGains(orbit8dPhase, pan8dLR);
								orbit8dPhase += orbit8dStep;
								if (orbit8dPhase >= Math.PI * 2.0) orbit8dPhase -= Math.PI * 2.0;
								float mid = (outL + outR) * 0.5f;
								float side = (outL - outR) * 0.25f;
								outL = (mid + side) * pan8dLR[0] * 1.28f;
								outR = (mid - side) * pan8dLR[1] * 1.28f;
							}

							// Lush Damped Stereo Schroeder Reverb (Slowed + Reverb / Concert Hall)
							if (revActive && reverbDsp != null) {
								reverbDsp.processStereo(outL, outR, revWetNow, revFbNow, revDampNow, revOutLR);
								outL = revOutLR[0];
								outR = revOutLR[1];
							}

							// Soft tanh headroom limiter protects speakers from clipping on heavy EQ/AGC/Reverb
							if (eqActive || agcScale > 1.01f || revActive || mode8dNow) {
								if (outL > 0.85f || outL < -0.85f) outL = (float) Math.tanh(outL);
								if (outR > 0.85f || outR < -0.85f) outR = (float) Math.tanh(outR);
							}

							gain += gainStep;
							int scaledL = Math.round(outL * 32767.0f * gain * fadeEnv);
							if (scaledL > 32767) scaledL = 32767;
							else if (scaledL < -32768) scaledL = -32768;
							pcmBytes[idxL * 2] = (byte) (scaledL & 0xFF);
							pcmBytes[idxL * 2 + 1] = (byte) ((scaledL >>> 8) & 0xFF);

							if (channels >= 2) {
								gain += gainStep;
								int idxR = idxL + 1;
								int scaledR = Math.round(outR * 32767.0f * gain * fadeEnv);
								if (scaledR > 32767) scaledR = 32767;
								else if (scaledR < -32768) scaledR = -32768;
								pcmBytes[idxR * 2] = (byte) (scaledR & 0xFF);
								pcmBytes[idxR * 2 + 1] = (byte) ((scaledR >>> 8) & 0xFF);
							}

							monoRing[monoRingIdx] = channels >= 2 ? (rawL + rawR) * 0.5f : rawL;
							monoRingIdx = (monoRingIdx + 1) & 511;
						}
						currentGain = target;

						// True 16-band Goertzel log-frequency spectrum analyzer + RMS Auto-Gain Control!
						float[] mags = computeGoertzelBands(monoRing, monoRingIdx, sampleRate);
						float rms = (float) Math.sqrt(sumSq / Math.max(1, sampleCount));
						if (autoNormalize) {
							agcGain = computeNextAgcGain(agcGain, rms);
						} else {
							agcGain = 1.0f;
						}
						float subBass = (mags[0] * 0.45f + mags[1] * 0.35f + mags[2] * 0.20f);
						float onset = Math.max(0.0f, subBass - prevBassEnergy * 1.08f);
						prevBassEnergy = prevBassEnergy * 0.84f + subBass * 0.16f;

						audioLevel = audioLevel * 0.62f + Math.min(1.0f, rms * 3.0f) * 0.38f;
						beatEnergy = Math.max(beatEnergy * 0.80f, Math.min(1.0f, onset * 2.5f + subBass * 0.72f));
						bpmTimelineMs += header.ms_per_frame() / Math.max(0.5, playbackRate);
						bpmTracker.recordFrame(Math.round(bpmTimelineMs), onset, subBass);

						synchronized (visualizerBands) {
							for (int b = 0; b < BAND_COUNT; b++) {
								float targetBar = mags[b];
								smoothBands[b] = targetBar > smoothBands[b]
									? smoothBands[b] * 0.35f + targetBar * 0.65f
									: smoothBands[b] * 0.78f + targetBar * 0.22f;
								visualizerBands[b] = smoothBands[b];
							}
						}

						float rateNow = playbackRate;
						if (Math.abs(rateNow - 1.0f) < 0.002f) {
							// Update continuity tail in case user toggles Slowed/Nightcore seamlessly mid-song
							if (frameSamples > 0) {
								if (prevFrameTail.length < channels) prevFrameTail = new short[channels];
								int tailBase = (frameSamples - 1) * channels;
								for (int ch = 0; ch < channels; ch++) {
									int pIdx = (tailBase + ch) * 2;
									prevFrameTail[ch] = (short) ((pcmBytes[pIdx + 1] << 8) | (pcmBytes[pIdx] & 0xFF));
								}
							}
							line.write(pcmBytes, 0, byteLen);
						} else {
							if (prevFrameTail.length < channels) prevFrameTail = new short[channels];
							int maxOutFrames = (int) Math.ceil(frameSamples / Math.max(0.5, rateNow)) + 4;
							int neededBytes = maxOutFrames * channels * 2;
							if (resampledBytes.length < neededBytes) {
								resampledBytes = new byte[neededBytes];
							}
							int outFrames = resamplePcm16(pcmBytes, frameSamples, channels, rateNow, resamplePhase, prevFrameTail, resampledBytes);
							if (outFrames > 0) {
								line.write(resampledBytes, 0, outFrames * channels * 2);
							}
						}
						elapsedMs += header.ms_per_frame();

						// Seamless A-B chorus/segment loop trigger
						long loopB = loopEndMs;
						long loopA = loopStartMs;
						if (loopA >= 0L && loopB >= loopA + 1000L && elapsedMs >= loopB && seekRequestMs.get() < 0L) {
							seekRequestMs.set(loopA);
						}

						if (rampingDownToPause && fadeEnv <= 0.001f) {
							pauseRequested.set(false);
							paused.set(true);
							lastMeasuredNano = 0L;
							line.stop();
						}
					}
				} finally {
					try {
						bitstream.close();
					} catch (Exception ignored) {
					}
				}

				if (!needSeekRestart) {
					break;
				}
			}

			if (completedNaturally && sessionCounter.get() == sessionId && line != null) {
				line.drain();
				if (sessionCounter.get() == sessionId) {
					playing.set(false);
					buffering.set(false);
					Runnable cb = onTrackFinished;
					if (cb != null) {
						cb.run();
					}
				}
			}
		} catch (Exception e) {
			if (sessionCounter.get() == sessionId) {
				playing.set(false);
				buffering.set(false);
				var errCb = onError;
				if (errCb != null) {
					errCb.accept(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
				}
			}
		} finally {
			buffer.cancel();
			if (line != null) {
				try {
					line.stop();
					line.close();
				} catch (Exception ignored) {
				}
			}
			if (activeLine == line) {
				activeLine = null;
			}
		}
	}

	/**
	 * Real-time median inter-onset BPM estimator (74–176 BPM octave-folded, zero GC per frame).
	 * Automatically adapts when the player switches Slowed (0.82x) or Nightcore (1.25x)!
	 */
	public static final class BpmTracker {
		private final long[] onsets = new long[12];
		private final double[] scratchBpms = new double[12];
		private int count = 0;
		private int head = 0;
		private long lastOnsetMs = -10_000L;
		private volatile double smoothedBpm = 0.0;

		public synchronized void reset() {
			count = 0;
			head = 0;
			lastOnsetMs = -10_000L;
			smoothedBpm = 0.0;
		}

		public synchronized void recordFrame(long timeMs, float onset, float subBass) {
			if (onset > 0.14f && subBass > 0.24f && (timeMs - lastOnsetMs) >= 260L) {
				recordOnset(timeMs);
			}
		}

		public synchronized void recordOnset(long timeMs) {
			if (count > 0 && timeMs <= lastOnsetMs) return;
			lastOnsetMs = timeMs;
			onsets[head] = timeMs;
			head = (head + 1) % onsets.length;
			if (count < onsets.length) count++;
			if (count < 4) return;

			int valid = 0;
			int start = (head - count + onsets.length) % onsets.length;
			for (int i = 1; i < count; i++) {
				long t0 = onsets[(start + i - 1) % onsets.length];
				long t1 = onsets[(start + i) % onsets.length];
				long dt = t1 - t0;
				if (dt < 240L || dt > 1700L) continue;
				double bpm = 60_000.0 / dt;
				while (bpm < 74.0) bpm *= 2.0;
				while (bpm > 176.0) bpm *= 0.5;
				scratchBpms[valid++] = bpm;
			}
			if (valid < 3) return;
			Arrays.sort(scratchBpms, 0, valid);
			double median = scratchBpms[valid / 2];
			if (smoothedBpm <= 1.0) {
				smoothedBpm = median;
			} else {
				smoothedBpm = smoothedBpm * 0.72 + median * 0.28;
			}
		}

		public int getBpm() {
			double v = smoothedBpm;
			return v >= 60.0 ? (int) Math.round(v) : 0;
		}
	}

	/**
	 * Smooth constant-power 8D stereo orbit gains (rotates sound gently around headphones with depth swell).
	 */
	public static void compute8dChannelGains(double phaseRad, float[] outLR) {
		double pan = 0.5 + 0.44 * Math.sin(phaseRad);
		double depth = 0.90 + 0.10 * Math.cos(phaseRad);
		outLR[0] = (float) (Math.cos(pan * Math.PI * 0.5) * depth);
		outLR[1] = (float) (Math.sin(pan * Math.PI * 0.5) * depth);
	}

	/**
	 * Zero-GC stereo 4-comb low-pass-damped Schroeder reverb + allpass diffuser for lush Room, Hall & Slowed+Reverb!
	 */
	public static final class StereoReverbDsp {
		final int sampleRate;
		private final float[][] combBufL = new float[4][];
		private final float[][] combBufR = new float[4][];
		private final int[] combIdxL = new int[4];
		private final int[] combIdxR = new int[4];
		private final float[] combLpL = new float[4];
		private final float[] combLpR = new float[4];
		private final float[] apBufL;
		private final float[] apBufR;
		private int apIdxL = 0, apIdxR = 0;

		private static final int[] BASE_L = {1307, 1559, 1789, 2027};
		private static final int[] BASE_R = {1361, 1609, 1847, 2089};

		public StereoReverbDsp(int sampleRate) {
			this.sampleRate = Math.max(8000, sampleRate);
			double scale = this.sampleRate / 44100.0;
			for (int i = 0; i < 4; i++) {
				combBufL[i] = new float[Math.max(64, (int) Math.round(BASE_L[i] * scale))];
				combBufR[i] = new float[Math.max(64, (int) Math.round(BASE_R[i] * scale))];
			}
			apBufL = new float[Math.max(32, (int) Math.round(347 * scale))];
			apBufR = new float[Math.max(32, (int) Math.round(389 * scale))];
		}

		public void clear() {
			for (int i = 0; i < 4; i++) {
				Arrays.fill(combBufL[i], 0.0f);
				Arrays.fill(combBufR[i], 0.0f);
				combLpL[i] = 0.0f;
				combLpR[i] = 0.0f;
				combIdxL[i] = 0;
				combIdxR[i] = 0;
			}
			Arrays.fill(apBufL, 0.0f);
			Arrays.fill(apBufR, 0.0f);
			apIdxL = 0;
			apIdxR = 0;
		}

		public void processStereo(float inL, float inR, float wet, float feedback, float damping, float[] outLR) {
			float fb = Math.max(0.0f, Math.min(0.86f, feedback));
			float damp = Math.max(0.05f, Math.min(0.65f, damping));
			float dampInv = 1.0f - damp;
			float w = Math.max(0.0f, Math.min(0.65f, wet));
			float monoIn = (inL + inR) * 0.35f;

			float sumL = 0.0f, sumR = 0.0f;
			for (int i = 0; i < 4; i++) {
				float[] bL = combBufL[i];
				int iL = combIdxL[i];
				float yL = bL[iL];
				combLpL[i] = yL * dampInv + combLpL[i] * damp;
				bL[iL] = monoIn + inL * 0.35f + combLpL[i] * fb;
				combIdxL[i] = (iL + 1 < bL.length) ? (iL + 1) : 0;
				sumL += yL;

				float[] bR = combBufR[i];
				int iR = combIdxR[i];
				float yR = bR[iR];
				combLpR[i] = yR * dampInv + combLpR[i] * damp;
				bR[iR] = monoIn + inR * 0.35f + combLpR[i] * fb;
				combIdxR[i] = (iR + 1 < bR.length) ? (iR + 1) : 0;
				sumR += yR;
			}

			// 1-stage stereo allpass diffusion for velvety non-metallic reverb tail
			float xL = sumL * 0.27f;
			float bufOutL = apBufL[apIdxL];
			float wetL = bufOutL - xL * 0.5f;
			apBufL[apIdxL] = xL + bufOutL * 0.5f;
			apIdxL = (apIdxL + 1 < apBufL.length) ? (apIdxL + 1) : 0;

			float xR = sumR * 0.27f;
			float bufOutR = apBufR[apIdxR];
			float wetR = bufOutR - xR * 0.5f;
			apBufR[apIdxR] = xR + bufOutR * 0.5f;
			apIdxR = (apIdxR + 1 < apBufR.length) ? (apIdxR + 1) : 0;

			float dry = 1.0f - w * 0.42f;
			outLR[0] = inL * dry + wetL * w;
			outLR[1] = inR * dry + wetR * w;
		}
	}

	/**
	 * Smooth real-time RMS Auto-Gain Control (AGC) step for consistent loudness across quiet and mastered tracks.
	 * Uses fast downward attack (prevents loud jumps) and gentle upward release, ignoring near-silence noise floors.
	 */
	public static float computeNextAgcGain(float currentAgc, float frameRms) {
		float cur = Float.isNaN(currentAgc) ? 1.0f : Math.max(0.55f, Math.min(1.65f, currentAgc));
		if (Float.isNaN(frameRms) || frameRms < 0.015f) {
			return cur + (1.0f - cur) * 0.015f;
		}
		float target = Math.max(0.55f, Math.min(1.65f, 0.19f / frameRms));
		float alpha = target < cur ? 0.14f : 0.035f;
		return Math.max(0.55f, Math.min(1.65f, cur + (target - cur) * alpha));
	}

	/**
	 * Seamless C0 linear-interpolated 16-bit PCM resampler for real-time Slowed / Chill / Sped Up / Nightcore DSP.
	 * Preserves fractional phase and previous frame tail across consecutive MP3 frames for zero clicks/pops!
	 */
	public static int resamplePcm16(
		byte[] srcBytes, int srcFrames, int channels,
		double rate, double[] phaseInOut, short[] prevFrameTail,
		byte[] dstBytes
	) {
		if (srcFrames <= 0 || channels <= 0 || rate <= 0.1) return 0;
		double phase = phaseInOut[0];
		int outFrames = 0;
		int maxOutFrames = dstBytes.length / (channels * 2);

		while (phase < srcFrames && outFrames < maxOutFrames) {
			int i1 = (int) Math.floor(phase);
			double frac = phase - i1;
			for (int ch = 0; ch < channels; ch++) {
				short s0;
				if (i1 <= 0) {
					s0 = prevFrameTail[ch];
				} else {
					int idx0 = ((i1 - 1) * channels + ch) * 2;
					s0 = (short) ((srcBytes[idx0 + 1] << 8) | (srcBytes[idx0] & 0xFF));
				}
				int safeI1 = Math.min(srcFrames - 1, Math.max(0, i1));
				int idx1 = (safeI1 * channels + ch) * 2;
				short s1 = (short) ((srcBytes[idx1 + 1] << 8) | (srcBytes[idx1] & 0xFF));

				int interp = (int) Math.round(s0 + (s1 - s0) * frac);
				if (interp > 32767) interp = 32767;
				else if (interp < -32768) interp = -32768;

				int dstIdx = (outFrames * channels + ch) * 2;
				dstBytes[dstIdx] = (byte) (interp & 0xFF);
				dstBytes[dstIdx + 1] = (byte) ((interp >>> 8) & 0xFF);
			}
			outFrames++;
			phase += rate;
		}

		// Save last sample of current frame for seamless boundary continuity into next MP3 frame
		int lastBase = (srcFrames - 1) * channels;
		for (int ch = 0; ch < channels; ch++) {
			int idx = (lastBase + ch) * 2;
			prevFrameTail[ch] = (short) ((srcBytes[idx + 1] << 8) | (srcBytes[idx] & 0xFF));
		}
		phaseInOut[0] = Math.max(0.0, phase - srcFrames);
		return outFrames;
	}

	/**
	 * Lightweight Hann-windowed 16-band Goertzel DFT over 256 mono samples (~5.8ms window at 44.1kHz).
	 * Produces real perceptual frequency energies across bass (55Hz), vocals (360Hz-3kHz), and treble (11kHz).
	 */
	public static float[] computeGoertzelBands(float[] ring, int writeIdx, int sampleRate) {
		float[] out = new float[BAND_COUNT];
		int n = 256;
		int sr = Math.max(8000, sampleRate);
		int mask = ring.length - 1;
		int start = (writeIdx - n) & mask;

		for (int b = 0; b < BAND_COUNT; b++) {
			double freq = Math.min(BAND_FREQS_HZ[b], sr * 0.46);
			double omega = (2.0 * Math.PI * freq) / sr;
			double coeff = 2.0 * Math.cos(omega);
			double s0, s1 = 0.0, s2 = 0.0;
			for (int i = 0; i < n; i++) {
				// Hann window prevents spectral leakage across bands
				double win = 0.5 * (1.0 - Math.cos((2.0 * Math.PI * i) / (n - 1)));
				double x = ring[(start + i) & mask] * win;
				s0 = x + coeff * s1 - s2;
				s2 = s1;
				s1 = s0;
			}
			double power = Math.max(0.0, s1 * s1 + s2 * s2 - coeff * s1 * s2);
			double mag = Math.sqrt(power) / (n * 0.25);
			// Gentle treble compensation (music naturally rolls off ~3dB/octave at high frequencies)
			double tilt = 1.0 + b * 0.14;
			double perceptual = Math.log1p(mag * tilt * 5.2) / Math.log(6.2);
			out[b] = (float) Math.max(0.0, Math.min(1.0, perceptual));
		}
		return out;
	}

	private void decayVisualizer(float[] smoothBands) {
		audioLevel *= 0.85f;
		beatEnergy *= 0.85f;
		synchronized (visualizerBands) {
			for (int i = 0; i < BAND_COUNT; i++) {
				smoothBands[i] *= 0.82f;
				visualizerBands[i] = smoothBands[i];
			}
		}
	}

	/**
	 * Thread-safe growable byte buffer that downloads once while supporting concurrent streaming reads & instant restarts for seeking.
	 */
	private static final class ProgressiveBuffer {
		private final Object lock = new Object();
		private byte[] data = new byte[256 * 1024];
		private int size = 0;
		private boolean eof = false;
		private boolean cancelled = false;
		private IOException error = null;

		void pumpFrom(InputStream in) {
			byte[] chunk = new byte[16384];
			try (in) {
				int read;
				while (!cancelled && (read = in.read(chunk)) != -1) {
					synchronized (lock) {
						if (size + read > data.length) {
							int nextCap = Math.max(data.length * 2, size + read + 65536);
							data = Arrays.copyOf(data, nextCap);
						}
						System.arraycopy(chunk, 0, data, size, read);
						size += read;
						lock.notifyAll();
					}
				}
			} catch (IOException e) {
				if (!cancelled) {
					synchronized (lock) {
						error = e;
					}
				}
			} finally {
				synchronized (lock) {
					eof = true;
					lock.notifyAll();
				}
			}
		}

		void waitForAtLeast(int minBytes) throws InterruptedException {
			synchronized (lock) {
				while (!eof && !cancelled && size < minBytes) {
					lock.wait(100);
				}
			}
		}

		void cancel() {
			synchronized (lock) {
				cancelled = true;
				eof = true;
				lock.notifyAll();
			}
		}

		IOException getError() {
			synchronized (lock) {
				return error;
			}
		}

		InputStream openReader() {
			return new InputStream() {
				private int pos = 0;

				@Override
				public int read() throws IOException {
					byte[] one = new byte[1];
					int n = read(one, 0, 1);
					return n == -1 ? -1 : (one[0] & 0xFF);
				}

				@Override
				public int read(byte[] b, int off, int len) throws IOException {
					synchronized (lock) {
						while (pos >= size && !eof && !cancelled) {
							try {
								lock.wait(100);
							} catch (InterruptedException e) {
								Thread.currentThread().interrupt();
								return -1;
							}
						}
						if (cancelled) return -1;
						if (pos >= size) {
							if (error != null) throw error;
							return -1;
						}
						int avail = Math.min(len, size - pos);
						System.arraycopy(data, pos, b, off, avail);
						pos += avail;
						return avail;
					}
				}
			};
		}
	}
}
