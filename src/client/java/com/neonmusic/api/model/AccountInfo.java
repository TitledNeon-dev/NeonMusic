package com.neonmusic.api.model;

public record AccountInfo(
	long uid,
	String login,
	String displayName,
	boolean hasPlus
) {
	public String bestName() {
		if (displayName != null && !displayName.isBlank()) {
			return displayName;
		}
		if (login != null && !login.isBlank()) {
			return login;
		}
		return "User #" + uid;
	}
}
