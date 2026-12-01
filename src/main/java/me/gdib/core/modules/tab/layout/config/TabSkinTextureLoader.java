package me.gdib.core.modules.tab.layout.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.modules.tab.config.TabSkinsConfig;
import me.gdib.core.modules.tab.layout.TabSkinTextureManager;
import me.gdib.core.modules.tab.layout.model.TabSkinTexture;

public final class TabSkinTextureLoader {

	private final TabSkinsConfig skinsConfig;
	private final TabSkinTextureManager textureManager;
	private final Set<String> loadedIdentifiers;

	public TabSkinTextureLoader(TabSkinsConfig skinsConfig, TabSkinTextureManager textureManager) {
		this.skinsConfig = Objects.requireNonNull(skinsConfig, "TabSkinsConfig cannot be null");

		this.textureManager = Objects.requireNonNull(textureManager, "TabSkinTextureManager cannot be null");

		this.loadedIdentifiers = new LinkedHashSet<>();
	}

	public void load() {

		FileConfiguration config = skinsConfig.getConfiguration();

		Map<String, TabSkinTexture> texturesToRegister = new LinkedHashMap<>();

		// Read skin identifiers directly from the root of skins.yml.
		for (String identifier : config.getKeys(false)) {

			ConfigurationSection section = config.getConfigurationSection(identifier);

			// Ignore entries that are not configuration sections.
			if (section == null) {
				continue;
			}

			String value = section.getString("value");
			String signature = section.getString("signature");

			// Ignore default or incomplete entries.
			if (value == null || value.isBlank()) {
				continue;
			}

			TabSkinTexture texture = new TabSkinTexture(value, signature, TabSkinTexture.Source.CUSTOM);

			texturesToRegister.put(identifier, texture);
		}

		// Remove textures previously loaded from this configuration.
		unregisterPreviousTextures();

		// Register the new textures.
		for (Map.Entry<String, TabSkinTexture> entry : texturesToRegister.entrySet()) {

			textureManager.registerOrReplace(entry.getKey(), entry.getValue());

			loadedIdentifiers.add(entry.getKey());
		}
	}

	private void unregisterPreviousTextures() {

		for (String identifier : loadedIdentifiers) {
			textureManager.unregister(identifier);
		}

		loadedIdentifiers.clear();
	}

	public Set<String> getLoadedIdentifiers() {
		return Collections.unmodifiableSet(new LinkedHashSet<>(loadedIdentifiers));
	}

	public int getLoadedTextureCount() {
		return loadedIdentifiers.size();
	}

	public void unload() {
		unregisterPreviousTextures();
	}
}
