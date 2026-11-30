package me.gdib.core.modules.tab.skin;

import java.net.URI;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.modules.tab.config.TabConfig;
import me.gdib.core.modules.tab.layout.model.TabSkinTexture;

public final class MineSkinSkinLoader {

    private final TabConfig tabConfig;
    private final MineSkinConfig mineSkinConfig;
    private final MineSkinService mineSkinService;

    private final ConcurrentMap<String, CompletableFuture<TabSkinTexture>>
            pendingRequests;

    public MineSkinSkinLoader(
            TabConfig tabConfig,
            MineSkinConfig mineSkinConfig,
            MineSkinService mineSkinService
    ) {
        this.tabConfig = Objects.requireNonNull(
                tabConfig,
                "TabConfig cannot be null"
        );

        this.mineSkinConfig = Objects.requireNonNull(
                mineSkinConfig,
                "MineSkinConfig cannot be null"
        );

        this.mineSkinService = Objects.requireNonNull(
                mineSkinService,
                "MineSkinService cannot be null"
        );

        this.pendingRequests = new ConcurrentHashMap<>();
    }

    public void load() {

        if (!mineSkinConfig.isEnabled()) {
            return;
        }

        FileConfiguration config = tabConfig.getConfiguration();

        ConfigurationSection section =
                config.getConfigurationSection("mineskin.skins");

        if (section == null) {
            return;
        }

        Map<String, String> skinsToLoad = new java.util.LinkedHashMap<>();

        // 1. Validate all configured skins before requesting generation.
        for (String identifier : section.getKeys(false)) {

            String path = identifier + ".url";
            String skinUrl = section.getString(path);

            if (skinUrl == null || skinUrl.isBlank()) {
                throw new IllegalArgumentException(
                        "Missing MineSkin URL at: mineskin.skins."
                                + path
                );
            }

            validateSkinUrl(identifier, skinUrl);

            skinsToLoad.put(identifier, skinUrl.trim());
        }

        // 2. Request texture generation.
        for (Map.Entry<String, String> entry : skinsToLoad.entrySet()) {

            String identifier = entry.getKey();
            String skinUrl = entry.getValue();

            CompletableFuture<TabSkinTexture> future =
                    mineSkinService.requestTexture(
                            identifier,
                            skinUrl
                    );

            pendingRequests.put(identifier, future);

            future.whenComplete((texture, error) -> {

                // Remove only the request associated with this future.
                pendingRequests.remove(identifier, future);
            });
        }
    }

    private void validateSkinUrl(
            String identifier,
            String skinUrl
    ) {

        try {
            URI uri = URI.create(skinUrl.trim());

            String scheme = uri.getScheme();

            if (scheme == null
                    || (!scheme.equalsIgnoreCase("http")
                    && !scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null) {

                throw new IllegalArgumentException(
                        "MineSkin URL must be a valid HTTP or HTTPS URL."
                );
            }

        } catch (IllegalArgumentException exception) {

            throw new IllegalArgumentException(
                    "Invalid MineSkin URL for skin: " + identifier,
                    exception
            );
        }
    }

    public Map<String, CompletableFuture<TabSkinTexture>>
            getPendingRequests() {

        return Collections.unmodifiableMap(
                new java.util.LinkedHashMap<>(pendingRequests)
        );
    }

    public int getPendingRequestCount() {
        return pendingRequests.size();
    }

    public void unload() {
        // MineSkinService owns the lifecycle of the shared requests.
        // Do not cancel futures that may also be used by other consumers.
        pendingRequests.clear();
    }
}
