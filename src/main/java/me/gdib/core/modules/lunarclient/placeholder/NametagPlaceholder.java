package me.gdib.core.modules.lunarclient.placeholder;

import me.gdib.core.modules.lunarclient.nametag.NametagContext;

/** Supplies a value for a placeholder using both target and viewer context. */
public interface NametagPlaceholder {
	String resolve(NametagContext context);
}
