package org.example.service;

import org.example.config.Database;
import org.example.vo.DealGame;
import org.example.vo.OwnedGame;
import org.example.vo.SpecialItem;
import org.example.vo.UserLibrary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.stream.Collectors;

public class DealsService {
    private static final Logger log = LoggerFactory.getLogger(DealsService.class);

    public static final int MIN_BIG_DISCOUNT = 50;
    public static final int AUTO_NOTIFY_MIN_DISCOUNT = 70;

    private final Database db;
    private final SteamApi steamApi;

    private static volatile DealsService instance;

    private DealsService() {
        this.db = Database.getInstance();
        this.steamApi = SteamApi.getInstance();
    }

    public static DealsService getInstance() {
        if (instance == null) {
            synchronized (DealsService.class) {
                if (instance == null) {
                    instance = new DealsService();
                }
            }
        }
        return instance;
    }

    public void registerUser(long chatId) {
        db.registerUser(chatId);
    }

    public boolean linkSteamAccount(long chatId, String profileInput) {
        Long steamId = steamApi.resolveSteamId(profileInput);
        if (steamId != null) {
            db.saveUserSteamId(chatId, steamId);
            return true;
        }
        return false;
    }

    public Long getLinkedSteamId(long chatId) {
        return db.getUserSteamId(chatId);
    }

    public void unlinkSteamAccount(long chatId) {
        db.unlinkUserSteamId(chatId);
    }

    private List<String> getOrFetchGenres(int appId) {
        List<String> cached = db.getCachedGenres(appId);
        if (cached != null) return cached;

        List<String> fetched = steamApi.fetchGameGenres(appId);
        db.cacheGenres(appId, fetched);
        return fetched;
    }

    public List<DealGame> getWishlistDeals(Long steamId) {
        List<DealGame> wishlistDeals = new ArrayList<>();
        List<Integer> appIds = steamApi.fetchWishlistAppIds(steamId, 15);

        for (int appId : appIds) {
            DealGame deal = steamApi.fetchGameDealDetails(appId, true);
            if (deal != null) {
                db.cacheGenres(appId, deal.genres());
                if (deal.discountPercent() > 0) {
                    wishlistDeals.add(deal);
                }
            }
        }
        return wishlistDeals;
    }

    public List<DealGame> getTopBigDiscounts() {
        return findTopDiscounts(MIN_BIG_DISCOUNT);
    }

    private List<DealGame> findTopDiscounts(int minDiscountPercent) {
        List<SpecialItem> filtered = steamApi.fetchSpecialsList().stream()
                .filter(item -> item.discountPercent() >= minDiscountPercent)
                .sorted((a, b) -> Integer.compare(b.discountPercent(), a.discountPercent()))
                .limit(5)
                .toList();

        List<DealGame> topDeals = new ArrayList<>();
        for (SpecialItem item : filtered) {
            List<String> genres = getOrFetchGenres(item.id());
            topDeals.add(new DealGame(
                    item.id(),
                    item.name(),
                    item.discountPercent(),
                    item.originalPrice() / 100.0,
                    item.finalPrice() / 100.0,
                    genres,
                    false
            ));
        }
        return topDeals;
    }

    public List<DealGame> getPersonalizedDeals(long chatId) {
        Long steamId = db.getUserSteamId(chatId);
        if (steamId == null) {
            return Collections.emptyList();
        }

        List<DealGame> results = new ArrayList<>(getWishlistDeals(steamId));

        Set<Integer> alreadyIncluded = results.stream()
                .map(DealGame::appId)
                .collect(Collectors.toSet());

        UserLibrary library = steamApi.getUserLibrary(steamId);
        if (library != null && !library.topPlayed().isEmpty() && results.size() < 5) {
            List<DealGame> genreDeals = findRecommendedByGenre(library, alreadyIncluded);
            for (DealGame deal : genreDeals) {
                if (results.size() >= 5) break;
                results.add(deal);
            }
        }

        for (DealGame deal : results) {
            db.markAsNotified(chatId, deal.appId());
        }
        return results;
    }

    private List<DealGame> findRecommendedByGenre(UserLibrary library, Set<Integer> excludeAppIds) {
        Map<String, Integer> genreScores = new HashMap<>();
        for (OwnedGame game : library.topPlayed()) {
            for (String genre : getOrFetchGenres(game.appId())) {
                genreScores.merge(genre, game.playtimeMinutes(), Integer::sum);
            }
        }

        Set<String> topGenres = genreScores.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(3)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());

        if (topGenres.isEmpty()) return Collections.emptyList();

        List<DealGame> recommendations = new ArrayList<>();
        for (SpecialItem item : steamApi.fetchSpecialsList()) {
            if (item.discountPercent() <= 0 || library.allOwnedAppIds().contains(item.id()) || excludeAppIds.contains(item.id())) {
                continue;
            }

            List<String> dealGenres = getOrFetchGenres(item.id());
            if (dealGenres.stream().anyMatch(topGenres::contains)) {
                recommendations.add(new DealGame(
                        item.id(),
                        item.name(),
                        item.discountPercent(),
                        item.originalPrice() / 100.0,
                        item.finalPrice() / 100.0,
                        dealGenres,
                        false
                ));
            }
            if (recommendations.size() >= 5) break;
        }
        return recommendations;
    }

    public Map<Long, List<DealGame>> collectPendingNotifications() {
        Map<Long, List<DealGame>> notificationsToSend = new LinkedHashMap<>();
        Map<Long, Long> users = db.getAllUsers();

        for (Map.Entry<Long, Long> entry : users.entrySet()) {
            long chatId = entry.getKey();
            Long steamId = entry.getValue();

            try {
                List<DealGame> candidates = new ArrayList<>();

                if (steamId != null && steamId > 0) {
                    candidates.addAll(getWishlistDeals(steamId));

                    UserLibrary library = steamApi.getUserLibrary(steamId);
                    if (library != null && !library.topPlayed().isEmpty()) {
                        Set<Integer> wishIds = candidates.stream().map(DealGame::appId).collect(Collectors.toSet());
                        candidates.addAll(findRecommendedByGenre(library, wishIds));
                    }
                } else {
                    candidates.addAll(findTopDiscounts(AUTO_NOTIFY_MIN_DISCOUNT));
                }

                List<DealGame> newDealsForUser = new ArrayList<>();
                for (DealGame deal : candidates) {
                    if (!db.wasAlreadyNotified(chatId, deal.appId())) {
                        newDealsForUser.add(deal);
                        db.markAsNotified(chatId, deal.appId());
                    }
                }

                if (!newDealsForUser.isEmpty()) {
                    notificationsToSend.put(chatId, newDealsForUser);
                }
            } catch (Exception e) {
                log.error("Errore elaborazione notifiche per chatId {}", chatId, e);
            }
        }
        return notificationsToSend;
    }
}
