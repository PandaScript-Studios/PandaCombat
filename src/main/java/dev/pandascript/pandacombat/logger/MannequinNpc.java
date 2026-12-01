package dev.pandascript.pandacombat.logger;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;

import java.util.function.Consumer;

/**
 * Spawns a mannequin (Minecraft 1.21.9+). Kept in its own class and only loaded when mannequins exist, so older
 * servers never try to load the Mannequin type.
 */
final class MannequinNpc {

    private MannequinNpc() {
    }

    static LivingEntity spawn(Location at, Player player, Component description, Consumer<LivingEntity> setup) {
        return at.getWorld().spawn(at, Mannequin.class, false, m -> {
            m.setProfile(ResolvableProfile.resolvableProfile(player.getPlayerProfile()));
            m.setDescription(description);
            setup.accept(m);
        });
    }
}
