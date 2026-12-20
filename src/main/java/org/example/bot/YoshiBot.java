package org.example.bot;

import org.example.config.ConfigurationManager;
import org.example.service.DealsService;
import org.example.vo.DealGame;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.longpolling.interfaces.LongPollingUpdateConsumer;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.send.SendPhoto;
import org.telegram.telegrambots.meta.api.objects.InputFile;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class YoshiBot implements LongPollingUpdateConsumer {
    private static final Logger log = LoggerFactory.getLogger(YoshiBot.class);

    private final TelegramClient telegramClient;
    private final DealsService dealsService;
    private final ExecutorService executor;

    public YoshiBot() {
        String token = ConfigurationManager.getInstance().getBotToken();
        this.telegramClient = new OkHttpTelegramClient(token);
        this.dealsService = DealsService.getInstance();
        this.executor = Executors.newVirtualThreadPerTaskExecutor();
    }

    @Override
    public void consume(List<Update> updates) {
        for (Update update : updates) {
            executor.submit(() -> processUpdate(update));
        }
    }

    private void processUpdate(Update update) {
        if (!update.hasMessage() || !update.getMessage().hasText()) return;

        long chatId = update.getMessage().getChatId();
        String text = update.getMessage().getText().trim();
        log.debug("Ricevuto comando '{}' da chatId {}", text, chatId);

        if (text.equals("/start")) {
            dealsService.registerUser(chatId);
            sendText(chatId, """
                    👋 Benvenuto! Controllo gli sconti Steam per te e ti avviso automaticamente quando escono nuove offerte.
                    
                    🔥 *Uso immediato (senza account):*
                    Scrivi `/consigli` o `/sconti` per vedere subito i mega-sconti (dal -%d%% in su).
                    
                    🎯 *Wishlist & Consigli su misura (opzionale):*
                    Collega il profilo: `/collega <link_profilo_o_steamid>`
                    Rimuovi il profilo: `/scollega`
                    """.formatted(DealsService.MIN_BIG_DISCOUNT));

        } else if (text.startsWith("/collega ")) {
            String input = text.substring(9).trim();
            if (dealsService.linkSteamAccount(chatId, input)) {
                Long steamId = dealsService.getLinkedSteamId(chatId);
                sendText(chatId, "✅ Account collegato! (`" + steamId + "`)\nControllerò sia la tua *Wishlist* che i tuoi generi preferiti (ricorda di lasciare *Dettagli di gioco* su Pubblico).");
            } else {
                sendText(chatId, "❌ Non riesco a trovare questo profilo Steam. Controlla il link o lo SteamID64.");
            }

        } else if (text.equals("/scollega")) {
            dealsService.unlinkSteamAccount(chatId);
            sendText(chatId, "🗑️ Profilo Steam scollegato. Riceverai comunque gli avvisi per i grandi sconti generali.");

        } else if (text.equals("/sconti")) {
            sendBigDiscounts(chatId);

        } else if (text.equals("/consigli")) {
            if (dealsService.getLinkedSteamId(chatId) == null) {
                sendBigDiscounts(chatId);
                return;
            }

            sendText(chatId, "🔍 Controllo la tua Wishlist e la tua libreria Steam...");
            List<DealGame> deals = dealsService.getPersonalizedDeals(chatId);

            if (deals.isEmpty()) {
                sendText(chatId, "😕 Nessun gioco in Wishlist o nei tuoi generi è in saldo oggi (o il profilo è privato). Ecco i mega-sconti attivi:");
                sendBigDiscounts(chatId);
                return;
            }

            for (DealGame deal : deals) {
                sendDealCard(chatId, deal, false);
            }
        }else if (text.equals("/help")) {
            sendHelpMessage(chatId);
        }else {
            sendText(chatId, "❓ Comando non riconosciuto. Usa `/help` per vedere l'elenco completo dei comandi disponibili.");
        }
    }

    public void checkAndNotifyAllUsers() {
        log.info("Avvio invio notifiche automatiche sconti...");
        Map<Long, List<DealGame>> pending = dealsService.collectPendingNotifications();

        for (Map.Entry<Long, List<DealGame>> entry : pending.entrySet()) {
            long chatId = entry.getKey();
            for (DealGame deal : entry.getValue()) {
                sendDealCard(chatId, deal, true);
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        log.info("Invio notifiche automatiche completato.");
    }

    private void sendBigDiscounts(long chatId) {
        sendText(chatId, "🔥 Cerco i giochi con gli sconti più alti su Steam (almeno -" + DealsService.MIN_BIG_DISCOUNT + "%)...");
        List<DealGame> bigDeals = dealsService.getTopBigDiscounts();

        if (bigDeals.isEmpty()) {
            sendText(chatId, "😕 Al momento non ci sono offerte in evidenza sopra il -" + DealsService.MIN_BIG_DISCOUNT + "%. Riprova più tardi!");
            return;
        }

        for (DealGame deal : bigDeals) {
            sendDealCard(chatId, deal, false);
        }
    }

    private void sendDealCard(long chatId, DealGame deal, boolean isAutoAlert) {
        String header = isAutoAlert ? "🔔 *NUOVO SCONTO RILEVATO!*\n" : "";
        String badge = deal.fromWishList() ? "⭐ *Dalla tua Lista dei desideri!*\n" : "";
        String safeName = escapeMarkdown(deal.name());
        String genresText = deal.genres().isEmpty() ? "N/D" : escapeMarkdown(String.join(", ", deal.genres()));

        String caption = String.format(
                "%s%s🎮 *%s*\n💸 Sconto: *-%d%%* (%.2f€ → *%.2f€*)\n🏷 Generi: %s",
                header,
                badge,
                safeName,
                deal.discountPercent(),
                deal.originalPrice(),
                deal.finalPrice(),
                genresText
        );

        InlineKeyboardButton steamBtn = InlineKeyboardButton.builder()
                .text("🛒 Pagina Steam")
                .url(deal.steamStoreUrl())
                .build();

        InlineKeyboardButton steamDbBtn = InlineKeyboardButton.builder()
                .text("📈 Grafico SteamDB")
                .url(deal.steamDbUrl())
                .build();

        InlineKeyboardMarkup keyboard = InlineKeyboardMarkup.builder()
                .keyboardRow(new InlineKeyboardRow(steamBtn, steamDbBtn))
                .build();

        try {
            telegramClient.execute(SendPhoto.builder()
                    .chatId(chatId)
                            .photo(new InputFile(deal.headerImageUrl()))
                    .caption(caption)
                    .parseMode("Markdown")
                    .replyMarkup(keyboard)
                    .build());
        } catch (Exception e) {
            log.error("Immagine non disponibile per appId {}, invio scheda solo testo: {}", deal.appId(), e.getMessage());
            try {
                telegramClient.execute(SendMessage.builder()
                        .chatId(chatId)
                        .text(caption)
                        .parseMode("Markdown")
                        .replyMarkup(keyboard)
                        .build());
            } catch (Exception ex) {
                log.error("Errore invio card gioco {} a chatId {}", deal.appId(), chatId, ex);
            }
        }
    }

    private void sendText(long chatId, String text) {
        try {
            telegramClient.execute(SendMessage.builder()
                    .chatId(chatId)
                    .text(text)
                    .parseMode("Markdown")
                    .build());
        } catch (Exception e) {
            log.error("Errore invio messaggio testo a chatId {}", chatId, e);
        }
    }

    private String escapeMarkdown(String text) {
        if (text == null) return "";
        return text.replace("_", "\\_")
                .replace("*", "\\*")
                .replace("[", "\\[")
                .replace("`", "\\`");
    }

    public void shutdown() {
        executor.shutdown();
    }

    private void sendHelpMessage(long chatId) {
        sendText(chatId, """
                📖 *Elenco comandi disponibili:*
                
                🎯 `/consigli` — Mostra i giochi in sconto dalla tua *Wishlist* e dai tuoi generi preferiti (oppure i mega-sconti se non hai collegato Steam).
                🔥 `/sconti` — Mostra subito i migliori sconti attivi su Steam (dal -%d%% in su).
                🔗 `/collega <link_o_steamid>` — Collega il tuo profilo Steam pubblico per ricevere consigli su misura.
                🗑️ `/scollega` — Rimuove il profilo Steam collegato.
                ℹ️ `/help` — Mostra questo messaggio di aiuto.
                
                🔔 *Notifiche automatiche:*
                Il bot controlla lo store ogni 6 ore e ti avvisa automaticamente quando compare un nuovo sconto!
                """.formatted(DealsService.MIN_BIG_DISCOUNT));
    }
}
