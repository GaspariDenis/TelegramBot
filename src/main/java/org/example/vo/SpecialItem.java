package org.example.vo;


import com.google.gson.annotations.SerializedName;

public record SpecialItem(
        int id,
        String name,
        @SerializedName("discount_percent") int discountPercent,
        @SerializedName("original_price") int originalPrice,
        @SerializedName("final_price") int finalPrice
) {}
