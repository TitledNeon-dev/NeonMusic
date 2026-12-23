package com.neonmusic.net;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLSocketFactory;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/**
 * Zero-dependency pure-Java MQTT 3.1.1 QoS-0 pub/sub client (TCP & TLS) with dynamic multi-topic
 * subscribe/unsubscribe and automatic broker failover.
 */
public class MqttPresenceClient {
	public record BrokerEndpoint(String host, int port, boolean tls) {}

	// Ordered fastest-first based on live handshake latency benchmarks
	public static final List<BrokerEndpoint> DEFAULT_BROKERS = List.of(
		new BrokerEndpoint("broker.hivemq.com", 1883, false),
		new BrokerEndpoint("test.mosquitto.org", 1883, false),
		new BrokerEndpoint("broker.emqx.io", 8883, true)
	);

	private static final Logger LOGGER = LoggerFactory.getLogger("NeonMusic-Presence");
	private static final int CONNECT_TIMEOUT_MS = 4500;
	private static final int KEEPALIVE_SEC = 28;

	private final List<BrokerEndpoint> brokers;
	private final BiConsumer<String, byte[]> onMessage;
	private final Runnable onConnected;
	private final Set<String> subscribedTopics = ConcurrentHashMap.newKeySet();
	private final AtomicBoolean running = new AtomicBoolean(false);
	private final AtomicBoolean connected = new AtomicBoolean(false);
	private final AtomicInteger packetIdSeq = new AtomicInteger(1);
	private final Object writeLock = new Object();

	private volatile String connectedBrokerLabel = "";
	private volatile Socket activeSocket = null;
	private volatile OutputStream activeOut = null;
	private volatile Thread workerThread = null;
	private volatile Thread pingThread = null;

	public MqttPresenceClient(List<BrokerEndpoint> brokers, BiConsumer<String, byte[]> onMessage) {
		this(brokers, onMessage, null);
	}

	public MqttPresenceClient(List<BrokerEndpoint> brokers, BiConsumer<String, byte[]> onMessage, Runnable onConnected) {
		this.brokers = (brokers == null || brokers.isEmpty()) ? DEFAULT_BROKERS : List.copyOf(brokers);
		this.onMessage = onMessage;
		this.onConnected = onConnected;
	}

	public boolean isConnected() {
		return connected.get();
	}

	public String getConnectedBrokerLabel() {
		return connected.get() ? connectedBrokerLabel : "";
	}

	public void start() {
		if (!running.compareAndSet(false, true)) return;
		Thread t = new Thread(this::runLoop, "NeonMusic-PresenceMQTT");
		t.setDaemon(true);
		this.workerThread = t;
		t.start();
	}

	public void subscribe(String topic) {
		if (topic == null || topic.isBlank()) return;
		if (!subscribedTopics.add(topic)) return;
		if (connected.get()) {
			sendSubscribeFrame(topic);
		}
	}

	public void unsubscribe(String topic) {
		if (topic == null || topic.isBlank()) return;
		if (!subscribedTopics.remove(topic)) return;
		if (connected.get()) {
			sendUnsubscribeFrame(topic);
		}
	}

	public void clearSubscriptions() {
		for (String t : List.copyOf(subscribedTopics)) {
			unsubscribe(t);
		}
		subscribedTopics.clear();
	}

	public void publish(String topic, byte[] payload) {
		if (!connected.get() || topic == null || topic.isBlank() || payload == null) return;
		OutputStream out = activeOut;
		if (out == null) return;
		try {
			byte[] pkt = encodePublish(topic, payload);
			synchronized (writeLock) {
				out.write(pkt);
				out.flush();
			}
		} catch (IOException e) {
			closeActiveSocket();
		}
	}

	public void disconnect() {
		running.set(false);
		connected.set(false);
		connectedBrokerLabel = "";
		subscribedTopics.clear();
		try {
			OutputStream out = activeOut;
			if (out != null) {
				synchronized (writeLock) {
					out.write(new byte[]{(byte) 0xE0, 0x00}); // MQTT DISCONNECT
					out.flush();
				}
			}
		} catch (Exception ignored) {
		}
		closeActiveSocket();
		Thread w = workerThread;
		if (w != null) w.interrupt();
		Thread p = pingThread;
		if (p != null) p.interrupt();
	}

	private void sendSubscribeFrame(String topic) {
		OutputStream out = activeOut;
		if (out == null) return;
		int pid = nextPacketId();
		try {
			synchronized (writeLock) {
				out.write(encodeSubscribe(pid, topic));
				out.flush();
			}
		} catch (IOException e) {
			closeActiveSocket();
		}
	}

	private void sendUnsubscribeFrame(String topic) {
		OutputStream out = activeOut;
		if (out == null) return;
		int pid = nextPacketId();
		try {
			synchronized (writeLock) {
				out.write(encodeUnsubscribe(pid, topic));
				out.flush();
			}
		} catch (IOException e) {
			closeActiveSocket();
		}
	}

	private int nextPacketId() {
		int pid = packetIdSeq.getAndIncrement() & 0x7FFF;
		return pid == 0 ? 1 : pid;
	}

	private void runLoop() {
		int attempt = 0;
		while (running.get()) {
			BrokerEndpoint ep = brokers.get(attempt % brokers.size());
			attempt++;
			try {
				runSingleSession(ep);
			} catch (Exception e) {
				if (running.get()) {
					LOGGER.info("NeonMusic presence relay {}:{} disconnected ({})", ep.host(), ep.port(), e.getMessage());
				}
			} finally {
				connected.set(false);
				connectedBrokerLabel = "";
				closeActiveSocket();
			}
			if (!running.get()) break;
			try {
				long backoffMs = Math.min(8_000L, 1200L + (attempt / brokers.size()) * 2000L);
				Thread.sleep(backoffMs);
			} catch (InterruptedException ie) {
				break;
			}
		}
	}

	private void runSingleSession(BrokerEndpoint ep) throws IOException {
		Socket sock;
		if (ep.tls()) {
			Socket raw = new Socket();
			raw.connect(new InetSocketAddress(ep.host(), ep.port()), CONNECT_TIMEOUT_MS);
			SSLSocketFactory sf = (SSLSocketFactory) SSLSocketFactory.getDefault();
			sock = sf.createSocket(raw, ep.host(), ep.port(), true);
		} else {
			sock = new Socket();
			sock.connect(new InetSocketAddress(ep.host(), ep.port()), CONNECT_TIMEOUT_MS);
		}
		sock.setTcpNoDelay(true);
		sock.setSoTimeout(KEEPALIVE_SEC * 1800);
		this.activeSocket = sock;

		OutputStream out = sock.getOutputStream();
		this.activeOut = out;
		DataInputStream in = new DataInputStream(new BufferedInputStream(sock.getInputStream(), 8192));

		String clientId = "nm-" + UUID.randomUUID().toString().replace("-", "").substring(0, 14);
		synchronized (writeLock) {
			out.write(encodeConnect(clientId, KEEPALIVE_SEC));
			out.flush();
		}

		int first = in.readUnsignedByte();
		if ((first & 0xF0) != 0x20) throw new IOException("Expected CONNACK, got 0x" + Integer.toHexString(first));
		int remLen = readRemainingLength(in);
		byte[] connack = new byte[remLen];
		in.readFully(connack);
		if (remLen < 2 || connack[1] != 0) throw new IOException("CONNACK rejected: code=" + (remLen >= 2 ? connack[1] : -1));

		this.connectedBrokerLabel = ep.host() + (ep.tls() ? " (TLS)" : "");
		this.connected.set(true);
		LOGGER.info("NeonMusic presence connected to {}", connectedBrokerLabel);

		// Re-subscribe all currently watched player topics immediately on connect!
		for (String topic : List.copyOf(subscribedTopics)) {
			sendSubscribeFrame(topic);
		}
		startPingThread(sock);

		if (onConnected != null) {
			try { onConnected.run(); } catch (Exception ignored) {}
		}

		// Read incoming packets
		while (running.get() && !sock.isClosed()) {
			int hdr;
			try {
				hdr = in.readUnsignedByte();
			} catch (EOFException eof) {
				break;
			}
			int pktType = (hdr >>> 4) & 0x0F;
			int len = readRemainingLength(in);
			if (len < 0 || len > 32_768) {
				throw new IOException("Invalid MQTT frame length: " + len);
			}
			byte[] body = new byte[len];
			if (len > 0) in.readFully(body);

			if (pktType == 3) { // PUBLISH
				int qos = (hdr >>> 1) & 0x03;
				DecodedPublish pub = decodePublishBody(body, qos);
				if (pub != null && onMessage != null) {
					onMessage.accept(pub.topic(), pub.payload());
				}
			}
		}
	}

	private void startPingThread(Socket sessionSocket) {
		Thread prev = pingThread;
		if (prev != null) prev.interrupt();
		Thread p = new Thread(() -> {
			while (running.get() && connected.get() && activeSocket == sessionSocket && !sessionSocket.isClosed()) {
				try {
					Thread.sleep((KEEPALIVE_SEC - 6) * 1000L);
				} catch (InterruptedException e) {
					break;
				}
				if (!connected.get() || activeSocket != sessionSocket) break;
				try {
					OutputStream out = activeOut;
					if (out != null) {
						synchronized (writeLock) {
							out.write(new byte[]{(byte) 0xC0, 0x00}); // PINGREQ
							out.flush();
						}
					}
				} catch (IOException e) {
					closeActiveSocket();
					break;
				}
			}
		}, "NeonMusic-PresencePing");
		p.setDaemon(true);
		this.pingThread = p;
		p.start();
	}

	private void closeActiveSocket() {
		Socket s = activeSocket;
		activeSocket = null;
		activeOut = null;
		if (s != null) {
			try { s.close(); } catch (Exception ignored) {}
		}
	}

	// ==================== Pure-Java MQTT 3.1.1 Wire Codec (Unit-Tested) ====================

	public record DecodedPublish(String topic, byte[] payload) {}

	public static byte[] encodeConnect(String clientId, int keepAliveSec) {
		ByteArrayOutputStream varAndPayload = new ByteArrayOutputStream();
		writeUtf8(varAndPayload, "MQTT");
		varAndPayload.write(0x04); // Protocol level 4 = MQTT 3.1.1
		varAndPayload.write(0x02); // Clean Session
		varAndPayload.write((keepAliveSec >>> 8) & 0xFF);
		varAndPayload.write(keepAliveSec & 0xFF);
		writeUtf8(varAndPayload, clientId);
		return wrapPacket((byte) 0x10, varAndPayload.toByteArray());
	}

	public static byte[] encodeSubscribe(int packetId, String topic) {
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.write((packetId >>> 8) & 0xFF);
		body.write(packetId & 0xFF);
		writeUtf8(body, topic);
		body.write(0x00); // QoS 0
		return wrapPacket((byte) 0x82, body.toByteArray());
	}

	public static byte[] encodeUnsubscribe(int packetId, String topic) {
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.write((packetId >>> 8) & 0xFF);
		body.write(packetId & 0xFF);
		writeUtf8(body, topic);
		return wrapPacket((byte) 0xA2, body.toByteArray());
	}

	public static byte[] encodePublish(String topic, byte[] payload) {
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		writeUtf8(body, topic);
		if (payload != null && payload.length > 0) {
			body.writeBytes(payload);
		}
		return wrapPacket((byte) 0x30, body.toByteArray()); // QoS 0, retain=0
	}

	public static DecodedPublish decodePublishBody(byte[] body, int qos) {
		if (body == null || body.length < 2) return null;
		int topicLen = ((body[0] & 0xFF) << 8) | (body[1] & 0xFF);
		int offset = 2 + topicLen + (qos > 0 ? 2 : 0);
		if (offset > body.length) return null;
		String topic = new String(body, 2, topicLen, StandardCharsets.UTF_8);
		byte[] payload = new byte[body.length - offset];
		System.arraycopy(body, offset, payload, 0, payload.length);
		return new DecodedPublish(topic, payload);
	}

	public static byte[] encodeRemainingLength(int len) {
		ByteArrayOutputStream out = new ByteArrayOutputStream(4);
		int x = len;
		do {
			int digit = x % 128;
			x /= 128;
			if (x > 0) digit |= 0x80;
			out.write(digit);
		} while (x > 0);
		return out.toByteArray();
	}

	public static int readRemainingLength(DataInputStream in) throws IOException {
		int multiplier = 1;
		int value = 0;
		for (int i = 0; i < 4; i++) {
			int encodedByte = in.readUnsignedByte();
			value += (encodedByte & 127) * multiplier;
			if ((encodedByte & 128) == 0) return value;
			multiplier *= 128;
		}
		throw new IOException("Malformed MQTT remaining length");
	}

	private static byte[] wrapPacket(byte header, byte[] body) {
		byte[] rl = encodeRemainingLength(body.length);
		byte[] pkt = new byte[1 + rl.length + body.length];
		pkt[0] = header;
		System.arraycopy(rl, 0, pkt, 1, rl.length);
		System.arraycopy(body, 0, pkt, 1 + rl.length, body.length);
		return pkt;
	}

	private static void writeUtf8(ByteArrayOutputStream out, String s) {
		byte[] b = s.getBytes(StandardCharsets.UTF_8);
		out.write((b.length >>> 8) & 0xFF);
		out.write(b.length & 0xFF);
		out.writeBytes(b);
	}
}
