package org.example.config;

import io.github.cdimascio.dotenv.Dotenv;

public class ConfigurationManager {

    private static volatile ConfigurationManager instance;

    private final String botToken;
    private final String botUsername;
    private final String steamApiKey;
    private final String dbUrl;

    private ConfigurationManager() {
        Dotenv dotenv = Dotenv.configure()
                .ignoreIfMissing()
                .load();

        this.botToken = dotenv.get("BOT_TOKEN");
        this.botUsername = dotenv.get("BOT_USERNAME");
        this.steamApiKey = dotenv.get("KEY");
        this.dbUrl = dotenv.get("DB_URL");

        if (this.botToken == null || this.botToken.isBlank()) {
            throw new IllegalStateException(
                    "ERRORE CRITICO: BOT_TOKEN non trovato o vuoto nel file .env!"
            );
        }
    }

    public static ConfigurationManager getInstance() {
        if (instance == null) {
            synchronized (ConfigurationManager.class) {
                if (instance == null) {
                    instance = new ConfigurationManager();
                }
            }
        }
        return instance;
    }

    public String getBotToken() {
        return botToken;
    }

    public String getBotUsername() {
        return (botUsername != null && !botUsername.isBlank()) ? botUsername : "YoshiBot";
    }

    public String getSteamApiKey() {
        return steamApiKey;
    }

    public String getDbUrl() {
        return (dbUrl != null && !dbUrl.isBlank()) ? dbUrl : "jdbc:sqlite:steam_bot.db";
    }
}