package me.gdib.core.modules.lunarclient.integration;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.awt.Color;
import org.bukkit.Location;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.clans.service.ClanService;

/**
 * Optional Apollo bridge. Apollo classes are resolved reflectively so gdibCore
 * can still load when the Apollo plugin is not installed.
 */
public final class ApolloIntegration {
	public static final String PLUGIN_NAME = "Apollo-Bukkit";
	private static final String APOLLO_CLASS = "com.lunarclient.apollo.Apollo";
	private static final String NAMETAG_MODULE_CLASS = "com.lunarclient.apollo.module.nametag.NametagModule";
	private static final String NAMETAG_CLASS = "com.lunarclient.apollo.module.nametag.Nametag";
	private static final String VISIBILITY_CLASS = "com.lunarclient.apollo.module.nametag.NametagVisibilityOverride";
	private static final String LEGACY_SERIALIZER_CLASS = "net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer";

	private final Plugin plugin;
	private final TextFormatter textFormatter;
	private Object playerManager;
	private Object nametagModule;
	private Method overrideMethod;
	private Method resetMethod;
	private Method getPlayerMethod;
	private Method getPlayersMethod;
	private Object legacySerializer;
	private Method deserializeMethod;
	private Object waypointModule;
	private Class<?> waypointClass;
	private Class<?> blockLocationClass;
	private Class<?> waypointTextStyleClass;
	private boolean waypointAvailable;
	private Object teamModule;
	private Class<?> teamMemberClass;
	private boolean teamViewerAvailable;
	private boolean available;
	private boolean warned;

	public ApolloIntegration(Plugin plugin, TextFormatter textFormatter) {
		this.plugin = plugin;
		this.textFormatter = textFormatter;
	}

	public boolean initialize() {
		if (!Bukkit.getPluginManager().isPluginEnabled(PLUGIN_NAME))
			return false;
		try {
			ClassLoader loader = plugin.getClass().getClassLoader();
			Class<?> apolloClass = Class.forName(APOLLO_CLASS, true, loader);
			Object moduleManager = apolloClass.getMethod("getModuleManager").invoke(null);
			Object manager = apolloClass.getMethod("getPlayerManager").invoke(null);

			Class<?> moduleClass = Class.forName(NAMETAG_MODULE_CLASS, true, loader);
			this.nametagModule = invokeCompatible(moduleManager, "getModule", moduleClass);
			this.playerManager = manager;
			this.getPlayerMethod = findMethod(manager.getClass(), "getPlayer", UUID.class);
			this.getPlayersMethod = findMethod(manager.getClass(), "getPlayers");
			this.overrideMethod = findNamedMethod(nametagModule.getClass(), "overrideNametag", 3);
			this.resetMethod = findNamedMethod(nametagModule.getClass(), "resetNametag", 2);

			Class<?> serializerClass = Class.forName(LEGACY_SERIALIZER_CLASS, true, loader);
			this.legacySerializer = serializerClass.getMethod("legacySection").invoke(null);
			this.deserializeMethod = findMethod(serializerClass, "deserialize", String.class);
			this.available = nametagModule != null && overrideMethod != null && resetMethod != null
					&& getPlayerMethod != null && getPlayersMethod != null;
			if (!available)
				throw new IllegalStateException("Apollo Nametag API methods could not be resolved.");

			initializeWaypointSupport(moduleManager, loader);
			initializeTeamViewerSupport(moduleManager, loader);

			if (waypointAvailable) {
			    plugin.getLogger().info("Apollo Waypoint API initialized successfully.");
			}

			if (teamViewerAvailable) {
			    plugin.getLogger().info("Apollo Team Module API initialized successfully.");
			}

			return true;
		} catch (Throwable throwable) {
			warn("Apollo was detected, but its Nametag API could not be initialized. Lunar nametags remain disabled.",
					throwable);
			return false;
		}
	}

	public boolean isAvailable() {
		return available;
	}


	/**
	 * Initializes Apollo's Waypoint module independently from Nametag support.
	 * A missing Waypoint API must not disable the already-working Nametag API.
	 */
	private void initializeWaypointSupport(Object moduleManager, ClassLoader loader) {
		try {
			Class<?> moduleClass = Class.forName("com.lunarclient.apollo.module.waypoint.WaypointModule", true, loader);
			this.waypointModule = invokeCompatible(moduleManager, "getModule", moduleClass);
			this.waypointClass = Class.forName("com.lunarclient.apollo.module.waypoint.Waypoint", true, loader);
			this.blockLocationClass = Class.forName("com.lunarclient.apollo.common.location.ApolloBlockLocation", true, loader);
			this.waypointTextStyleClass = Class.forName("com.lunarclient.apollo.module.waypoint.WaypointTextStyle", true, loader);
            // Apollo exposes overloads for different recipient types. Do not
            // resolve by method name/parameter count alone: that can select
            // displayWaypoint(Recipients, Waypoint) instead of
            // displayWaypoint(ApolloPlayer, Waypoint).
            this.waypointAvailable = waypointModule != null && waypointClass != null
                    && blockLocationClass != null && waypointTextStyleClass != null
                    && hasNamedMethod(waypointModule.getClass(), "displayWaypoint", 2)
                    && hasNamedMethod(waypointModule.getClass(), "removeWaypoint", 2);
			if (!waypointAvailable) {
				throw new IllegalStateException("Apollo Waypoint API methods could not be resolved.");
			}
		} catch (Throwable throwable) {
			this.waypointAvailable = false;
			warn("Apollo Waypoint API could not be initialized. Beam and Waypoint markers remain disabled.", throwable);
		}
	}

	public boolean isWaypointAvailable() {
		return waypointAvailable;
	}

    private void initializeTeamViewerSupport(Object moduleManager, ClassLoader loader) {
        try {
            Class<?> moduleClass = Class.forName("com.lunarclient.apollo.module.team.TeamModule", true, loader);
            teamModule = invokeCompatible(moduleManager, "getModule", moduleClass);
            teamMemberClass = Class.forName("com.lunarclient.apollo.module.team.TeamMember", true, loader);
            teamViewerAvailable = teamModule != null && teamMemberClass != null
                    && hasNamedMethod(teamModule.getClass(), "updateTeamMembers", 2)
                    && hasNamedMethod(teamModule.getClass(), "resetTeamMembers", 1);
            if (!teamViewerAvailable) throw new IllegalStateException("Apollo Team API methods could not be resolved.");
        } catch (Throwable throwable) {
            teamViewerAvailable = false;
            warn("Apollo Team Module API could not be initialized; clan and ally markers remain disabled.", throwable);
        }
    }

    public boolean isTeamViewerAvailable() { return teamViewerAvailable; }

    /** Refreshes one viewer's teammates: own clan in green, allied clans in blue. */
    public void refreshTeamViewer(ClanService clans, Color clanColor, Color allyColor) {
        if (!teamViewerAvailable || clans == null || !clans.isReady()) return;
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            Object apolloViewer = getApolloPlayer(viewer.getUniqueId());
            if (apolloViewer == null) continue;
            Clan own = clans.getClanByMember(viewer.getUniqueId()).orElse(null);
            if (own == null) {
                try { invokeCompatible(teamModule, "resetTeamMembers", apolloViewer); }
                catch (Throwable throwable) { warn("Could not reset Lunar team markers for " + viewer.getName() + ".", throwable); }
                continue;
            }
            List<Object> members = new ArrayList<>();
            for (UUID memberId : own.getMembers().keySet()) addTeamMember(members, viewer, memberId, clanColor);
            for (UUID allyId : own.getAllies()) {
                Clan ally = clans.getClan(allyId).orElse(null);
                if (ally == null) continue;
                for (UUID memberId : ally.getMembers().keySet()) addTeamMember(members, viewer, memberId, allyColor);
            }
            try {
                Method update = findCompatibleMethod(teamModule.getClass(), "updateTeamMembers", 2, apolloViewer, members);
                if (update == null) throw new NoSuchMethodException("TeamModule.updateTeamMembers");
                invokeMethod(update, teamModule, apolloViewer, members);
            } catch (Throwable throwable) { warn("Could not update Lunar team markers for " + viewer.getName() + ".", throwable); }
        }
    }

    private void addTeamMember(List<Object> output, Player viewer, UUID memberId, Color color) {
        if (viewer.getUniqueId().equals(memberId)) return;
        Player member = Bukkit.getPlayer(memberId);
        if (member == null || !viewer.canSee(member) || !viewer.getWorld().equals(member.getWorld())) return;
        try {
            Object builder = teamMemberClass.getMethod("builder").invoke(null);
            invokeBuilder(builder, "playerUuid", memberId);
            invokeBuilder(builder, "markerColor", color);
            output.add(builder.getClass().getMethod("build").invoke(builder));
        } catch (Throwable throwable) {
            warn("Could not build Lunar team marker for " + memberId + ".", throwable);
        }
    }

	/** Displays or updates a server-managed waypoint for one Lunar viewer. */
    public boolean displayWaypoint(Object apolloViewer, String name, Location location, Color color,
            boolean showBeam, boolean showText, boolean showDistance, boolean highlightBlock) {
		if (!waypointAvailable || apolloViewer == null || name == null || location == null
				|| location.getWorld() == null || color == null) {
            return false;
        }
        try {
            Object blockLocationBuilder = blockLocationClass.getMethod("builder").invoke(null);
			invokeBuilder(blockLocationBuilder, "world", location.getWorld().getName());
			invokeBuilder(blockLocationBuilder, "x", location.getBlockX());
			invokeBuilder(blockLocationBuilder, "y", location.getBlockY());
			invokeBuilder(blockLocationBuilder, "z", location.getBlockZ());
			Object blockLocation = blockLocationBuilder.getClass().getMethod("build").invoke(blockLocationBuilder);

			Object styleBuilder = waypointTextStyleClass.getMethod("builder").invoke(null);
			invokeBuilder(styleBuilder, "showText", showText);
			invokeBuilder(styleBuilder, "showDistance", showText && showDistance);
			Object textStyle = styleBuilder.getClass().getMethod("build").invoke(styleBuilder);

			Object waypointBuilder = waypointClass.getMethod("builder").invoke(null);
			invokeBuilder(waypointBuilder, "name", textFormatter.stripColors(name));
			invokeBuilder(waypointBuilder, "location", blockLocation);
			invokeBuilder(waypointBuilder, "color", color);
			invokeBuilder(waypointBuilder, "preventRemoval", true);
			invokeBuilder(waypointBuilder, "hidden", false);
			invokeBuilder(waypointBuilder, "showBeam", showBeam);
			invokeBuilder(waypointBuilder, "highlightBlock", highlightBlock);
			invokeBuilder(waypointBuilder, "textStyle", textStyle);
            Object waypoint = waypointBuilder.getClass().getMethod("build").invoke(waypointBuilder);
            Method method = findCompatibleMethod(waypointModule.getClass(), "displayWaypoint", 2,
                    apolloViewer, waypoint);
            if (method == null) {
                throw new NoSuchMethodException("No Apollo displayWaypoint overload accepts "
                        + apolloViewer.getClass().getName() + " and " + waypoint.getClass().getName());
            }
            invokeMethod(method, waypointModule, apolloViewer, waypoint);
            return true;
        } catch (Throwable throwable) {
            warn("Could not display Lunar waypoint '" + name + "'.", throwable);
            return false;
        }
    }

	/** Removes a server-managed waypoint from one Lunar viewer. */
	public void removeWaypoint(Object apolloViewer, String name) {
		if (!waypointAvailable || apolloViewer == null || name == null) {
			return;
		}
        try {
            String normalizedName = textFormatter.stripColors(name);
            Method method = findCompatibleMethod(waypointModule.getClass(), "removeWaypoint", 2,
                    apolloViewer, normalizedName);
            if (method == null) {
                throw new NoSuchMethodException("No Apollo removeWaypoint overload accepts "
                        + apolloViewer.getClass().getName() + " and String");
            }
            invokeMethod(method, waypointModule, apolloViewer, normalizedName);
        } catch (Throwable throwable) {
            warn("Could not remove Lunar waypoint '" + name + "'.", throwable);
        }
    }

	private void invokeBuilder(Object builder, String methodName, Object argument) throws Exception {
		Method method = findCompatibleMethod(builder.getClass(), methodName, 1, argument);
		if (method == null) {
			throw new NoSuchMethodException(builder.getClass().getName() + "." + methodName);
		}
		method.invoke(builder, argument);
	}

	private Method findCompatibleMethod(Class<?> type, String name, int parameterCount, Object... arguments) {
		for (Method method : type.getMethods()) {
			if (!method.getName().equals(name) || method.getParameterCount() != parameterCount) {
				continue;
			}
			if (arguments.length == 0) {
				return method;
			}
			boolean compatible = true;
			Class<?>[] parameterTypes = method.getParameterTypes();
			for (int index = 0; index < arguments.length; index++) {
				Object argument = arguments[index];
				Class<?> parameterType = parameterTypes[index];
				if (argument == null) {
					compatible &= !parameterType.isPrimitive();
				} else if (parameterType.isPrimitive()) {
					compatible &= primitiveWrapper(parameterType).isAssignableFrom(argument.getClass());
				} else {
					compatible &= parameterType.isAssignableFrom(argument.getClass());
				}
			}
			if (compatible) {
				return method;
			}
		}
		return null;
	}

	private Class<?> primitiveWrapper(Class<?> type) {
		if (type == boolean.class) return Boolean.class;
		if (type == int.class) return Integer.class;
		if (type == long.class) return Long.class;
		if (type == float.class) return Float.class;
		if (type == double.class) return Double.class;
		if (type == short.class) return Short.class;
		if (type == byte.class) return Byte.class;
		if (type == char.class) return Character.class;
		return type;
	}

	/** Returns the currently registered Apollo players. */
	public Collection<?> getRegisteredPlayers() {
		if (!available)
			return java.util.Collections.emptyList();
		try {
			Object value = getPlayersMethod.invoke(playerManager);
			if (value instanceof Collection<?>)
				return (Collection<?>) value;
		} catch (Throwable throwable) {
			warn("Could not retrieve Apollo players.", throwable);
		}
		return java.util.Collections.emptyList();
	}

	public Object getApolloPlayer(UUID uuid) {
		if (!available)
			return null;
		try {
			Object value = getPlayerMethod.invoke(playerManager, uuid);
			return value instanceof Optional<?> ? ((Optional<?>) value).orElse(null) : value;
		} catch (Throwable throwable) {
			warn("Could not retrieve Apollo player " + uuid + ".", throwable);
			return null;
		}
	}

	/** Sends one target nametag to exactly one Lunar viewer. */
	public void override(Player target, Object apolloViewer, List<String> renderedLines, boolean selfView) {
		if (!available || target == null || apolloViewer == null || renderedLines == null)
			return;
		try {
			List<Object> components = new ArrayList<>(renderedLines.size());
			// Apollo renders the supplied line list in reverse visual order.
			// Keep gdibCore's formatter/YAML order intuitive (top to bottom),
			// adapting it here at the integration boundary.
			for (int index = renderedLines.size() - 1; index >= 0; index--) {
				String legacy = textFormatter.format(renderedLines.get(index));
				components.add(deserializeMethod.invoke(legacySerializer, legacy));
			}

			ClassLoader loader = plugin.getClass().getClassLoader();
			Class<?> nametagClass = Class.forName(NAMETAG_CLASS, true, loader);
			Object builder = nametagClass.getMethod("builder").invoke(null);
			invokeCompatible(builder, "lines", components);

			Class<?> visibilityClass = Class.forName(VISIBILITY_CLASS, true, loader);
			@SuppressWarnings({ "unchecked", "rawtypes" })
			Object visibility = Enum.valueOf((Class<? extends Enum>) visibilityClass.asSubclass(Enum.class),
					selfView ? "SHOWN" : "NONE");
			invokeCompatible(builder, "visibilityOverride", visibility);
			Object nametag = builder.getClass().getMethod("build").invoke(builder);
			invokeMethod(overrideMethod, nametagModule, apolloViewer, target.getUniqueId(), nametag);
		} catch (Throwable throwable) {
			warn("Could not update Lunar nametag for " + target.getName() + ".", throwable);
		}
	}

	/** Restores the target's vanilla nametag for one Lunar viewer. */
	public void reset(Player target, Object apolloViewer) {
		if (!available || target == null || apolloViewer == null)
			return;
		try {
			invokeMethod(resetMethod, nametagModule, apolloViewer, target.getUniqueId());
		} catch (Throwable throwable) {
			warn("Could not reset Lunar nametag for " + target.getName() + ".", throwable);
		}
	}

	private Object invokeCompatible(Object receiver, String name, Object argument) throws Exception {
		for (Method method : receiver.getClass().getMethods()) {
			if (method.getName().equals(name) && method.getParameterCount() == 1
					&& (argument == null || method.getParameterTypes()[0].isAssignableFrom(argument.getClass()))) {
				return method.invoke(receiver, argument);
			}
		}
		throw new NoSuchMethodException(receiver.getClass().getName() + "." + name);
	}

	private Method findMethod(Class<?> type, String name, Class<?>... parameterTypes) {
		try {
			return type.getMethod(name, parameterTypes);
		} catch (NoSuchMethodException exception) {
			return null;
		}
	}

    private boolean hasNamedMethod(Class<?> type, String name, int parameterCount) {
        for (Method method : type.getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == parameterCount) {
                return true;
            }
        }
        return false;
    }

	private Method findNamedMethod(Class<?> type, String name, int parameterCount) {
		for (Method method : type.getMethods()) {
			if (method.getName().equals(name) && method.getParameterCount() == parameterCount)
				return method;
		}
		return null;
	}

	private void invokeMethod(Method method, Object receiver, Object... arguments) throws Exception {
		try {
			method.invoke(receiver, arguments);
		} catch (InvocationTargetException exception) {
			Throwable cause = exception.getCause();
			if (cause instanceof Exception)
				throw (Exception) cause;
			throw exception;
		}
	}

	private void warn(String message, Throwable throwable) {
		if (warned)
			return;
		warned = true;
		plugin.getLogger()
				.warning(message + " Cause: " + throwable.getClass().getSimpleName() + ": " + throwable.getMessage());
	}
}
