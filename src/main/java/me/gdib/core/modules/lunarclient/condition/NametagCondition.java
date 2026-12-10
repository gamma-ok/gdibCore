package me.gdib.core.modules.lunarclient.condition;

import me.gdib.core.modules.lunarclient.nametag.NametagContext;

/**
 * Evaluates whether a configured nametag line should be visible to a viewer.
 */
public interface NametagCondition {
	boolean test(NametagContext context);
}
