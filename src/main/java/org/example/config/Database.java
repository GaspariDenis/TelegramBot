package org.example.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Database {
    private static final Logger log = LoggerFactory.getLogger(Database.class);
    private static final ConfigurationManager config = ConfigurationManager.getInstance();
    private static final String url = config.getDbUrl();

    private static Database instance;

    private Connection connection;

    private Database() {
        try {
            connection = DriverManager.getConnection(url);
            log.info("Database connection established");
        }catch (SQLException e){
            log.error("Connection failed. Error: " + e.getMessage());
        }
    }

    public static Database getInstance() {
        if(instance == null) {
            instance = new Database();
        }
        return instance;
    }

    public void registerUser(long chatId) {
        String query = "insert or ignore into user(chat_id, steam_id) values (?, NULL)";
        try{
            PreparedStatement statement = connection.prepareStatement(query);
            statement.setLong(1, chatId);
            statement.execute();
            log.info("User inserted successfully (steamId is null).");
        } catch (SQLException e) {
            log.error("Error while inserting user into database, chatId:"+ chatId +". Error: " + e.getMessage());
        }
    }

    public void saveUserSteamId(long chatId, long steamId) {
        String query = "insert into user(chat_id, steam_id, updated_at) values (?, ?, CURRENT_TIMESTAMP) " +
                       "on conflict(chat_id) do update set steam_id = excluded.steam_id, updated_at = excluded.updated_at";
        try {
            PreparedStatement statement = connection.prepareStatement(query);
            statement.setLong(1, chatId);
            statement.setLong(2, steamId);
            statement.execute();
            log.info("User inserted successfully with his steamId.");
        } catch (SQLException e) {
            log.error("Error while inserting user into database with also steamId, chatId:" + chatId  + "Error: " + e.getMessage());
        }
    }

    public Long getUserSteamId(long chatId) {
        String query = "select steam_id from user where chat_id = ?";
        try {
            PreparedStatement statement = connection.prepareStatement(query);
            statement.setLong(1, chatId);
            ResultSet rs = statement.executeQuery();
            if (rs.next()) {
                long id = rs.getLong("steam_id");
                return (rs.wasNull() || id <= 0) ? null : id;
            }
        } catch (SQLException e) {
            log.error("Error reading steamId from database with chatId:" + chatId + ". Error: " + e.getMessage());
        }
        return null;
    }

    public void unlinkUserSteamId(long chatId) {
        String query = "update user set steam_id = null, updated_at = CURRENT_TIMESTAMP where chat_id = ?";
        try {
            PreparedStatement statement = connection.prepareStatement(query);
            statement.setLong(1, chatId);
            statement.execute();
            log.info("SteamId unlinked successfully from chatId:" + chatId + ".");
        } catch (SQLException e) {
            log.error("Error while unlinking steamId from chatId:" + chatId + ". Error: " + e.getMessage());
        }
    }

    public Map<Long, Long> getAllUsers() {
        Map<Long, Long> users = new HashMap<>();
        String query = "select chat_id, steam_id from user";
        try{
             PreparedStatement statement = connection.prepareStatement(query);
             ResultSet rs = statement.executeQuery();
            while (rs.next()) {
                users.put(rs.getLong("chat_id"), rs.getLong("steam_id"));
            }
        } catch (SQLException e) {
            log.error("Errore while reading users table.", e);
        }
        return users;
    }

    public boolean wasAlreadyNotified(long chatId, int appId) {
        String sql = " select 1 from notified_deals " +
                "where chat_id = ? and app_id = ? and notified_at >= datetime('now', '-7 days')";
        try {
             PreparedStatement statement = connection.prepareStatement(sql);
            statement.setLong(1, chatId);
            statement.setInt(2, appId);
            return statement.executeQuery().next();
        } catch (SQLException e) {
            log.error("Errore controllo notified_deals per chatId {} appId {}", chatId, appId, e);
            return true;
        }
    }

    public void markAsNotified(long chatId, int appId) {
        String sql = "insert into notified_deals(chat_id, app_id, notified_at) values(?, ?, CURRENT_TIMESTAMP) " +
                "on conflict (chat_id, app_id) do update set notified_at = CURRENT_TIMESTAMP";
        try{
             PreparedStatement statement = connection.prepareStatement(sql);
            statement.setLong(1, chatId);
            statement.setInt(2, appId);
            statement.executeUpdate();
        } catch (SQLException e) {
            log.error("Errore salvataggio notified_deals per chatId {} appId {}", chatId, appId, e);
        }
    }

    public List<String> getCachedGenres(int appId) {
        String query = "select genres from game_cache where app_id = ? and cached_at >= datetime('now', '-7 days')";
        try {
            PreparedStatement statement = connection.prepareStatement(query);
            statement.setInt(1, appId);
            ResultSet rs = statement.executeQuery();
            if(rs.next()) {
                String in =  rs.getString("genres");
                return Arrays.asList(in.split(","));
            }
        } catch (SQLException e) {
            log.error("Error while getting genres from game_cache, appId:"+ appId +". Error: " + e.getMessage());
        }
        return null;
    }

    public void cacheGenres(int appId, List<String> genres) {
        String query = "insert into game_cache (app_id, genres, cached_at) values (?, ?, CURRENT_TIMESTAMP) " +
                "on conflict(app_id) do update set genres = excluded.genres, cached_at = CURRENT_TIMESTAMP";
        try {
            PreparedStatement statement = connection.prepareStatement(query);
            statement.setInt(1, appId);
            statement.setString(2, String.join(",", genres));
            statement.execute();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }
}
