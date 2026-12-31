package com.tvlive.rebuild;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ChannelStore {
    private static final String PREFERENCES_NAME = "tvlive_prefs";
    private static final String FAVORITES_KEY = "favorites";
    private static final String ASSET_FILE = "channels.json";
    private static final String CACHE_FILE = "channels_remote.json";
    private static final String REMOTE_URL =
            "https://raw.githubusercontent.com/liufengsuixue/tvlive-rebuild/main/data/channels.json";

    private final Context context;
    private final SharedPreferences preferences;

    public ChannelStore(Context context) {
        this.context = context.getApplicationContext();
        this.preferences = this.context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
    }

    public List<Channel> loadChannels() {
        Map<String, Channel> merged = new LinkedHashMap<>();
        for (Channel channel : readAssetChannels()) {
            merged.put(channel.getId(), channel);
        }
        for (Channel channel : readCachedChannels()) {
            merged.put(channel.getId(), channel);
        }
        return new ArrayList<>(merged.values());
    }

    public boolean updateFromRemote() throws IOException, org.json.JSONException {
        HttpURLConnection connection = (HttpURLConnection) new URL(REMOTE_URL).openConnection();
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(20000);
        connection.setRequestProperty("User-Agent", "TVLiveRebuild");
        connection.setInstanceFollowRedirects(true);
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + connection.getResponseCode());
            }
            String json = readLimited(connection.getInputStream(), 2 * 1024 * 1024);
            List<Channel> channels = Channel.fromJson(json);
            if (channels.isEmpty()) {
                throw new IOException("频道列表为空");
            }
            try (FileOutputStream output = context.openFileOutput(CACHE_FILE, Context.MODE_PRIVATE)) {
                output.write(json.getBytes(StandardCharsets.UTF_8));
            }
            return true;
        } finally {
            connection.disconnect();
        }
    }

    public Set<String> getFavorites() {
        return new HashSet<>(preferences.getStringSet(FAVORITES_KEY, new HashSet<>()));
    }

    public boolean isFavorite(String channelId) {
        return getFavorites().contains(channelId);
    }

    public void toggleFavorite(String channelId) {
        Set<String> favorites = getFavorites();
        if (!favorites.remove(channelId)) {
            favorites.add(channelId);
        }
        preferences.edit().putStringSet(FAVORITES_KEY, favorites).apply();
    }

    private List<Channel> readAssetChannels() {
        try (InputStream input = context.getAssets().open(ASSET_FILE)) {
            return Channel.fromJson(readLimited(input, 2 * 1024 * 1024));
        } catch (Exception exception) {
            return new ArrayList<>();
        }
    }

    private List<Channel> readCachedChannels() {
        try (FileInputStream input = context.openFileInput(CACHE_FILE)) {
            return Channel.fromJson(readLimited(input, 2 * 1024 * 1024));
        } catch (Exception exception) {
            return new ArrayList<>();
        }
    }

    private static String readLimited(InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > maxBytes) {
                throw new IOException("频道文件过大");
            }
            output.write(buffer, 0, count);
        }
        return output.toString(StandardCharsets.UTF_8.name());
    }
}
