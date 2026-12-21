package org.example.service;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;
import org.example.config.ConfigurationManager;
import org.example.vo.DealGame;
import org.example.vo.OwnedGame;
import org.example.vo.SpecialItem;
import org.example.vo.UserLibrary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class SteamApi {
    private static final Logger log = LoggerFactory.getLogger(SteamApi.class);

    private static final String URL = "https://api.steampowered.com";
    private static final String STORE_URL = "https://store.steampowered.com/api";
    private static final ConfigurationManager  config = ConfigurationManager.getInstance();

    private final String KEY;
    private final Gson gson;
    private final HttpClient httpClient;

    private static SteamApi instance;

    private SteamApi() {
        KEY = config.getSteamApiKey();
        gson = new Gson();
        httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_2)
                .build();
    }

    public static SteamApi getInstance() {
        if (instance == null) {
            instance = new SteamApi();
        }
        return instance;
    }

    // Clasi di deserializzazione per Gson
    private record VanityResponse(VanityData response) {}
    private record VanityData(int success, String steamid) {}

    private record OwnedGamesResponse(OwnedGamesData response) {}
    private record OwnedGamesData(List<RawGame> games) {}
    private record RawGame(int appid, @SerializedName("playtime_forever") int playtimeForever) {}

    private record WishlistResponse(WishlistData response) {}
    private record WishlistData(List<WishlistItem> items) {}
    private record WishlistItem(int appid) {}

    private record AppDetailsData(String name, @SerializedName("price_overview") PriceOverview priceOverview, List<GenreItem> genres) {}
    private record PriceOverview(@SerializedName("discount_percent") int discountPercent, int initial, @SerializedName("final") int finalPrice) {}
    private record GenreItem(String description) {}

    private record FeaturedResponse(SpecialsCategory specials) {}
    private record SpecialsCategory(List<SpecialItem> items) {}

    public Long resolveSteamId(String input) {
        String steamId = input.replaceAll("/+$", "");
        if (steamId.matches("\\d{17}")) {
            return Long.parseLong(steamId);
        }
        if (steamId.contains("/profiles/")) {
            String id = steamId.substring(steamId.indexOf("/profiles/") + 10);
            return id.matches("\\d{17}") ? Long.parseLong(id) : null;
        }
        String vanityName = steamId.contains("/id/") ? steamId.substring(steamId.indexOf("/id/") + 4) : steamId;

        try {
            String url = URL + "/ISteamUser/ResolveVanityURL/v1/?key=" + KEY + "&vanityurl=" + vanityName;
            VanityResponse parsed = gson.fromJson(getJson(url), VanityResponse.class);
            if (parsed != null && parsed.response() != null && parsed.response().success() == 1) {
                return Long.parseLong(parsed.response().steamid());
            }
        } catch (Exception e) {
            log.error("Errore di risoluzione steamId. Errore: {}", e.getMessage());
        }
        return null;
    }

    public UserLibrary getUserLibrary(Long steamId) {
        try {
            String url = URL + "/IPlayerService/GetOwnedGames/v1/?key=" + KEY
                    + "&steamid=" + steamId + "&include_played_free_games=true&format=json";
            OwnedGamesResponse parsed = gson.fromJson(getJson(url), OwnedGamesResponse.class);

            if (parsed == null || parsed.response() == null || parsed.response().games() == null || parsed.response().games().isEmpty()) {
                log.warn("Libreria vuota o privata per steamId {}", steamId);
                return null;
            }

            Set<Integer> allIds = new HashSet<>();
            List<OwnedGame> games = new ArrayList<>();

            for (RawGame g : parsed.response().games()) {
                allIds.add(g.appid());
                if (g.playtimeForever() > 30) {
                    games.add(new OwnedGame(g.appid(), g.playtimeForever()));
                }
            }

            games.sort((a, b) -> Integer.compare(b.playtimeMinutes(), a.playtimeMinutes()));
            List<OwnedGame> top5 = games.stream().limit(5).toList();
            return new UserLibrary(allIds, top5);
        } catch (Exception e) {
            log.error("Errore recupero libreria Steam per steamId {}: {}", steamId, e.getMessage());
            return null;
        }
    }

    public List<Integer> fetchWishlistAppIds(long steamId, int limit) {
        try {
            String url = URL + "/IWishlistService/GetWishlist/v1/?steamid=" + steamId;
            WishlistResponse parsed = gson.fromJson(getJson(url), WishlistResponse.class);

            if (parsed == null || parsed.response() == null || parsed.response().items() == null) {
                return Collections.emptyList();
            }
            return parsed.response().items().stream()
                    .limit(limit)
                    .map(WishlistItem::appid)
                    .toList();
        } catch (Exception e) {
            log.error("Errore lettura wishlist per steamId {}: {}", steamId, e.getMessage());
            return Collections.emptyList();
        }
    }

    public List<String> fetchGameGenres(int appId) {
        try {
            String url = STORE_URL + "/appdetails?appids=" + appId + "&cc=it&l=italian&filters=genres";
            JsonObject root = JsonParser.parseString(getJson(url)).getAsJsonObject();
            Thread.sleep(250);

            JsonObject appNode = root.getAsJsonObject(String.valueOf(appId));
            if (appNode != null && appNode.has("success") && appNode.get("success").getAsBoolean()) {
                JsonElement dataEl = appNode.get("data");
                if (dataEl != null && dataEl.isJsonObject()) {
                    AppDetailsData data = gson.fromJson(dataEl, AppDetailsData.class);
                    if (data != null && data.genres() != null) {
                        return data.genres().stream().map(GenreItem::description).toList();
                    }
                }
            }
        } catch (Exception e) {
            log.error("Errore recupero generi store per appId {}: {}", appId, e.getMessage());
        }
        return Collections.emptyList();
    }

    private String getJson(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 300 || response.statusCode() < 200) {
            throw new Exception("HTTP error code : " + response.statusCode());
        }
        return response.body();
    }

    public DealGame fetchGameDealDetails(int appId, boolean fromWishlist) {
        try {
            String url = STORE_URL + "/appdetails?appids=" + appId
                    + "&cc=it&l=italian&filters=basic,price_overview,genres";
            JsonObject root = JsonParser.parseString(getJson(url)).getAsJsonObject();
            Thread.sleep(250);

            JsonObject appNode = root.getAsJsonObject(String.valueOf(appId));
            if (appNode == null || !appNode.has("success") || !appNode.get("success").getAsBoolean()) {
                return null;
            }

            JsonElement dataEl = appNode.get("data");
            if (dataEl == null || !dataEl.isJsonObject()) return null;

            AppDetailsData data = gson.fromJson(dataEl, AppDetailsData.class);
            if (data == null || data.priceOverview() == null) return null;

            List<String> genres = (data.genres() == null)
                    ? Collections.emptyList()
                    : data.genres().stream().map(GenreItem::description).toList();

            PriceOverview price = data.priceOverview();
            return new DealGame(
                    appId,
                    data.name(),
                    price.discountPercent(),
                    price.initial() / 100.0,
                    price.finalPrice() / 100.0,
                    genres,
                    fromWishlist
            );
        } catch (Exception e) {
            log.error("Errore controllo prezzo store per appId {}: {}", appId, e.getMessage());
            return null;
        }
    }

    public List<SpecialItem> fetchSpecialsList(){
        try {
            String url = STORE_URL + "/featuredcategories/?cc=it&l=italian";
            FeaturedResponse parsed = gson.fromJson(getJson(url), FeaturedResponse.class);
            if (parsed == null || parsed.specials() == null || parsed.specials().items() == null) {
                return Collections.emptyList();
            }
            return parsed.specials().items();
        }catch (Exception e) {
            log.error("Errore recupero offerte speciali dallo Store Steam: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    public Long fetchGameId(String query) {
        try {
            if(query.matches("\\d+")) {
                Long gameId = Long.parseLong(query);
                String url = STORE_URL + "/appdetails?appids=" + query;
                JsonObject check = JsonParser.parseString(getJson(url)).getAsJsonObject();
                if(check != null && check.has("success") && check.get("success").getAsBoolean()) {
                    return gameId;
                }
                else{
                    return null;
                }
            }

            String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
            String url = STORE_URL + "/search?term=" + encoded + "&l=italian&cc=IT";
            JsonObject check = JsonParser.parseString(getJson(url)).getAsJsonObject();
            if(check.isJsonArray() && !check.isEmpty()) {
                return check.getAsJsonArray("items").get(0).getAsLong();
            }
            return null;
        }catch (Exception e) {
            log.error("Errore nella ricerca del gioco con query: {}. Errore: {}", query, e.getMessage());
            return null;
        }
    }
}
