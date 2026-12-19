package org.example.service;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.example.config.Database;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

public class SteamApi {
    private static final Logger log = LoggerFactory.getLogger(SteamApi.class);

    private static final String URL = "https://api.steampowered.com";

    private final String KEY;
    private final Database database;
    private final HttpClient httpClient;

    private static SteamApi instance;

    private SteamApi() {
        KEY = System.getenv("KEY");
        database = Database.getInstance();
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

    public String resolveSteamId(String input) {
        String steamId = input.replaceAll("/+$", "");
        if(steamId.matches("\\d{17}")) {
            return steamId;
        }
        if(steamId.contains("/profiles/")) {
            String id = steamId.substring(steamId.indexOf("/profiles/")+10);
            return id.matches("\\d{17}") ? id : null;
        }
        String vanityName = steamId.contains("/id/") ? steamId.substring(steamId.indexOf("/id/")+4) : steamId;

        try{
            String url = URL + "/ISteamUser/ResolveVanityURL/v1/key=" + KEY + "&vanityurl=" + vanityName;
            String json = getJson(url);
            JsonObject jsonObject = JsonParser.parseString(json).getAsJsonObject();
            return jsonObject.get("steamid").getAsString();
        } catch (Exception e) {
            log.error("Errore di risoluzione steamId.Errore: " + e.getMessage());
        }
        return null;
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
}
