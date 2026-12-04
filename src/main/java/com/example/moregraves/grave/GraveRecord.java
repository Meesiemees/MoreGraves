package com.example.moregraves.grave;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;

public record GraveRecord(
        UUID id,
        UUID ownerId,
        String ownerName,
        Location baseLocation,
        Location markerLocation,
        ItemStack[] storageContents,
        ItemStack[] armorContents,
        ItemStack offHand,
        ItemStack[] bonusContents,
        String headStyle,
        String deathCause,
        int storedExperience,
        long createdAtEpochSecond,
        long expiresAtEpochSecond
) {
}
