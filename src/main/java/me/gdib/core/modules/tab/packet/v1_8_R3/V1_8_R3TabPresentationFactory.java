package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.Objects;

import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.modules.tab.presentation.TabDisplayNameResolver;
import me.gdib.core.modules.tab.presentation.TabPresentationGroupResolver;
import me.gdib.core.modules.tab.presentation.TabPresentationSynchronizer;
import me.gdib.core.modules.tab.placeholder.TabPlaceholderService;

public final class V1_8_R3TabPresentationFactory {

	/**
	 * Crea el sincronizador de equipos para tagprefix y tagsuffix.
	 */

	public TabPresentationSynchronizer createSynchronizer(TabPresentationGroupResolver groupResolver,
			TabPlaceholderService placeholderService, TextFormatter textFormatter) {
		Objects.requireNonNull(groupResolver, "groupResolver");
		Objects.requireNonNull(placeholderService, "placeholderService");
		Objects.requireNonNull(textFormatter, "textFormatter");

		V1_8_R3PacketSender packetSender = new V1_8_R3PacketSender();

		V1_8_R3TabSortKeyFactory sortKeyFactory = new V1_8_R3TabSortKeyFactory();

		V1_8_R3TabTeamPacketFactory packetFactory = new V1_8_R3TabTeamPacketFactory(sortKeyFactory);

		V1_8_R3TabPresentationTeamManager teamManager = new V1_8_R3TabPresentationTeamManager(packetFactory,
				packetSender);

		return new V1_8_R3TabPresentationTeamSynchronizer(teamManager, groupResolver, placeholderService,
				textFormatter);
	}

	/**
	 * Crea el sincronizador de nombres utilizando un resolver compartido.
	 */
	public TabPresentationSynchronizer createPlayerInfoSynchronizer(TabDisplayNameResolver displayNameResolver) {

		Objects.requireNonNull(displayNameResolver, "displayNameResolver");

		V1_8_R3PacketSender packetSender = new V1_8_R3PacketSender();

		V1_8_R3TabPlayerInfoPacketFactory packetFactory = new V1_8_R3TabPlayerInfoPacketFactory();

		V1_8_R3TabPlayerInfoManager playerInfoManager = new V1_8_R3TabPlayerInfoManager(packetFactory, packetSender);

		return new V1_8_R3TabPlayerInfoSynchronizer(playerInfoManager, displayNameResolver);
	}

	/**
	 * Compatibilidad: crea internamente el resolver.
	 */
	public TabPresentationSynchronizer createPlayerInfoSynchronizer(TabPresentationGroupResolver groupResolver,
			TabPlaceholderService placeholderService, TextFormatter textFormatter) {

		Objects.requireNonNull(groupResolver, "groupResolver");
		Objects.requireNonNull(placeholderService, "placeholderService");
		Objects.requireNonNull(textFormatter, "textFormatter");

		TabDisplayNameResolver resolver = new TabDisplayNameResolver(groupResolver, placeholderService, textFormatter);

		return createPlayerInfoSynchronizer(resolver);
	}
}
