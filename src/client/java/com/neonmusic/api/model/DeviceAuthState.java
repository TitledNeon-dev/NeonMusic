package com.neonmusic.api.model;

public record DeviceAuthState(
	Status status,
	String verificationUrl,
	String localPortalUrl,
	String userCode,
	String deviceCode,
	int intervalSeconds,
	long expiresAtMs,
	String message
) {
	public enum Status {
		IDLE,
		STARTING,
		WAITING_FOR_USER,
		AUTHORIZED,
		EXPIRED,
		ERROR
	}

	public static DeviceAuthState idle() {
		return new DeviceAuthState(Status.IDLE, "", "", "", "", 5, 0L, "");
	}

	public String formattedCode() {
		if (userCode == null || userCode.isBlank()) {
			return "";
		}
		String upper = userCode.trim().toUpperCase();
		if (upper.length() == 8 && !upper.contains("-")) {
			return upper.substring(0, 4) + "-" + upper.substring(4);
		}
		return upper;
	}
}
