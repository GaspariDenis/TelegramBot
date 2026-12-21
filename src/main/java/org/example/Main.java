package org.example;

import org.example.bot.YoshiBot;
import org.example.config.ConfigurationManager;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class Main {
    static void main() {
        ConfigurationManager config = ConfigurationManager.getInstance();
        String botToken = config.getBotToken();

        YoshiBot yoshiBot = new YoshiBot();
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

        // Controllo automatico degli sconti: parte dopo 1 minuto dall'avvio e si ripete ogni 6 ore
        scheduler.scheduleAtFixedRate(yoshiBot::checkAndNotifyAllUsers, 1, 6, TimeUnit.HOURS);

        // Debug line
        // scheduler.scheduleAtFixedRate(yoshiBot::checkAndNotifyAllUsers, 5, 21600, TimeUnit.SECONDS);


        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            scheduler.shutdown();
            yoshiBot.shutdown();
        }));

        try (TelegramBotsLongPollingApplication botsApplication = new TelegramBotsLongPollingApplication()) {

            botsApplication.registerBot(botToken, yoshiBot);

            System.out.println("✅ Bot @" + config.getBotUsername() + " avviato con successo (v10.4.0)!");

            Thread.currentThread().join();
        } catch (Exception e) {
            System.err.println("❌ Errore durante l'esecuzione del bot:");
            e.printStackTrace();
        }
    }
}
