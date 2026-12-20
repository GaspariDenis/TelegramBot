package org.example.vo;

import java.util.List;

public record DealGame(
        int appId,
        String name,
        int discountPercent,
        double originalPrice,
        double finalPrice,
        List<String> genres,
        boolean fromWishList
) {
    public String steamStoreUrl() {
        return "https://steampowered.com/app/" + appId;
    }

    public String steamDbUrl() {
        return "https://steamdb.info/app/" + appId;
    }

    public String headerImageUrl() {
        return "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/"+ appId +"/header.jpg";
    }
}
