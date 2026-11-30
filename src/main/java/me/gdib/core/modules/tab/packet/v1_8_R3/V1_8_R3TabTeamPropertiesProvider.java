package me.gdib.core.modules.tab.packet.v1_8_R3;

import org.bukkit.entity.Player;

@FunctionalInterface
public interface V1_8_R3TabTeamPropertiesProvider {

    /**
     * Resolves the scoreboard team properties for a target player.
     *
     * @param viewer the player receiving the TAB layout
     * @param target the player whose team properties are requested
     * @return resolved team properties
     */
    V1_8_R3TabTeamProperties resolve(
            Player viewer,
            Player target
    );
}
