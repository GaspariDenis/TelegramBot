package org.example.vo;

import java.util.ArrayList;

public record DealGame(
        int appId,
        String name,
        int discountPercent,
        double originalPrice,
        double finalPrice,
        ArrayList<String> genres
) {
}
