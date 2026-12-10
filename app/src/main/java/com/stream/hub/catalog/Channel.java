package com.stream.hub.catalog;

public class Channel {
    private final String id;
    private final String name;
    private final String category;
    private final String logo;
    private final String streamUrl;

    public Channel(String id, String name, String category, String logo) {
        this(id, name, category, logo, "");
    }

    public Channel(
            String id, String name, String category,
            String logo, String streamUrl) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.logo = logo;
        this.streamUrl = streamUrl == null ? "" : streamUrl;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getCategory() { return category; }
    public String getLogo() { return logo; }
    public String getStreamUrl() { return streamUrl; }
}
