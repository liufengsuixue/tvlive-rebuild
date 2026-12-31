package com.tvlive.rebuild;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class Channel {
    private final String id;
    private final String name;
    private final String category;
    private final String logo;
    private final List<String> urls;

    public Channel(String id, String name, String category, String logo, List<String> urls) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.logo = logo;
        this.urls = urls;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getCategory() {
        return category;
    }

    public String getLogo() {
        return logo;
    }

    public List<String> getUrls() {
        return urls;
    }

    public static List<Channel> fromJson(String json) throws JSONException {
        JSONObject root = new JSONObject(json);
        JSONArray array = root.getJSONArray("channels");
        List<Channel> channels = new ArrayList<>();
        for (int index = 0; index < array.length(); index++) {
            JSONObject item = array.getJSONObject(index);
            JSONArray urlArray = item.optJSONArray("urls");
            List<String> urls = new ArrayList<>();
            if (urlArray != null) {
                for (int urlIndex = 0; urlIndex < urlArray.length(); urlIndex++) {
                    String url = urlArray.optString(urlIndex, "").trim();
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        urls.add(url);
                    }
                }
            }
            String id = item.optString("id", "").trim();
            String name = item.optString("name", "").trim();
            if (id.isEmpty() || name.isEmpty()) {
                continue;
            }
            channels.add(new Channel(
                    id,
                    name,
                    item.optString("category", "其他"),
                    item.optString("logo", ""),
                    urls
            ));
        }
        return channels;
    }
}
