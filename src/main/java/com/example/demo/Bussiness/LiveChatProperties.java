package com.example.demo.Bussiness;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Gemini 4 Live gerçek zamanlı sesli asistan (Ephemeral Token) yapılandırma ayarları.
 */
@Component
@ConfigurationProperties(prefix = "notep.live")
public class LiveChatProperties {

    private boolean enabled = true;
    private String model = "gemini-4-live";
    private String defaultVoice = "Puck";
    private int maxSessionsPerMinute = 5;
    private int sessionTtlMinutes = 30;
    private int newSessionWindowSeconds = 60;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getDefaultVoice() {
        return defaultVoice;
    }

    public void setDefaultVoice(String defaultVoice) {
        this.defaultVoice = defaultVoice;
    }

    public int getMaxSessionsPerMinute() {
        return maxSessionsPerMinute;
    }

    public void setMaxSessionsPerMinute(int maxSessionsPerMinute) {
        this.maxSessionsPerMinute = maxSessionsPerMinute;
    }

    public int getSessionTtlMinutes() {
        return sessionTtlMinutes;
    }

    public void setSessionTtlMinutes(int sessionTtlMinutes) {
        this.sessionTtlMinutes = sessionTtlMinutes;
    }

    public int getNewSessionWindowSeconds() {
        return newSessionWindowSeconds;
    }

    public void setNewSessionWindowSeconds(int newSessionWindowSeconds) {
        this.newSessionWindowSeconds = newSessionWindowSeconds;
    }
}
