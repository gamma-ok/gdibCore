package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.Objects;

import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.modules.tab.presentation.TabPresentationGroupResolver;
import me.gdib.core.modules.tab.presentation.TabPresentationSynchronizer;

public final class V1_8_R3TabPresentationFactory {

	/**
	 * Crea el sincronizador de equipos para tagprefix y tagsuffix.
	 */
	public TabPresentationSynchronizer createSynchronizer(TabPresentationGroupResolver groupResolver) {

		Objects.requireNonNull(groupResolver, "groupResolver");

		V1_8_R3PacketSender packetSender = new V1_8_R3PacketSender();

		V1_8_R3TabSortKeyFactory sortKeyFactory = new V1_8_R3TabSortKeyFactory();

		V1_8_R3TabTeamPacketFactory packetFactory = new V1_8_R3TabTeamPacketFactory(sortKeyFactory);

		V1_8_R3TabPresentationTeamManager teamManager = new V1_8_R3TabPresentationTeamManager(packetFactory,
				packetSender);

		return new V1_8_R3TabPresentationTeamSynchronizer(teamManager, groupResolver);
	}

	/**
	 * Crea el sincronizador de nombres de la lista TAB.
	 */
	public TabPresentationSynchronizer createPlayerInfoSynchronizer(TabPresentationGroupResolver groupResolver,
			TextFormatter textFormatter) {

		Objects.requireNonNull(groupResolver, "groupResolver");
		Objects.requireNonNull(textFormatter, "textFormatter");

		V1_8_R3PacketSender packetSender = new V1_8_R3PacketSender();

		V1_8_R3TabPlayerInfoPacketFactory packetFactory = new V1_8_R3TabPlayerInfoPacketFactory();

		V1_8_R3TabPlayerInfoManager playerInfoManager = new V1_8_R3TabPlayerInfoManager(packetFactory, packetSender);

		return new V1_8_R3TabPlayerInfoSynchronizer(playerInfoManager, groupResolver, textFormatter);
	}
}
