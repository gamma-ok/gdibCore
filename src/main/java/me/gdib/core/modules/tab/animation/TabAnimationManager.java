package me.gdib.core.modules.tab.animation;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import me.gdib.core.common.animation.AnimationManager;
import me.gdib.core.kernel.ModuleContext;

public final class TabAnimationManager {

	private static final String ANIMATION_KEY_PREFIX = "tab:";

	private final AnimationManager animationManager;

	private final Map<String, TabAnimation> animations;
	private final Map<String, Integer> currentIndices;

	public TabAnimationManager(ModuleContext context) {
		Objects.requireNonNull(context, "Module context cannot be null");

		this.animationManager = context.getService(AnimationManager.class);
		this.animations = new LinkedHashMap<>();
		this.currentIndices = new LinkedHashMap<>();
	}

	public synchronized void registerAnimation(TabAnimation animation) {
		Objects.requireNonNull(animation, "Animation cannot be null");

		String name = animation.getName();

		if (animations.containsKey(name)) {
			throw new IllegalArgumentException("Animation '" + name + "' is already registered.");
		}

		animations.put(name, animation);
		currentIndices.put(name, 0);
	}

	public synchronized void startAnimation(String name) {
		Objects.requireNonNull(name, "Animation name cannot be null");

		TabAnimation animation = animations.get(name);

		if (animation == null) {
			throw new IllegalArgumentException("Animation '" + name + "' is not registered.");
		}

		String animationKey = getAnimationKey(name);

		if (animationManager.isRunning(animationKey)) {
			return;
		}

		long intervalTicks = Math.max(1L, (animation.getChangeInterval() + 49L) / 50L);

		animationManager.start(animationKey, () -> advanceAnimation(name), intervalTicks, intervalTicks);
	}

	public synchronized boolean stopAnimation(String name) {
		Objects.requireNonNull(name, "Animation name cannot be null");

		if (!animations.containsKey(name)) {
			return false;
		}

		String animationKey = getAnimationKey(name);
		boolean wasRunning = animationManager.isRunning(animationKey);

		animationManager.stop(animationKey);
		currentIndices.put(name, 0);

		return wasRunning;
	}

	public synchronized void startAll() {
		for (String name : animations.keySet()) {
			startAnimation(name);
		}
	}

	public synchronized void stopAll() {
		for (String name : animations.keySet().toArray(String[]::new)) {
			stopAnimation(name);
		}
	}

	public synchronized String getCurrentText(String name) {
		Objects.requireNonNull(name, "Animation name cannot be null");

		TabAnimation animation = animations.get(name);

		if (animation == null) {
			return null;
		}

		int index = currentIndices.getOrDefault(name, 0);

		return animation.getTexts().get(index);
	}

	public synchronized boolean isRunning(String name) {
		Objects.requireNonNull(name, "Animation name cannot be null");

		if (!animations.containsKey(name)) {
			return false;
		}

		boolean running = animationManager.isRunning(getAnimationKey(name));

		if (!running) {
			currentIndices.put(name, 0);
		}

		return running;
	}

	public synchronized boolean isRegistered(String name) {
		Objects.requireNonNull(name, "Animation name cannot be null");
		return animations.containsKey(name);
	}

	private String getAnimationKey(String name) {
		return ANIMATION_KEY_PREFIX + name;
	}

	private synchronized void advanceAnimation(String name) {
		TabAnimation animation = animations.get(name);

		if (animation == null) {
			stopAnimation(name);
			return;
		}

		int nextIndex = currentIndices.getOrDefault(name, 0) + 1;

		if (nextIndex >= animation.getTextCount()) {
			nextIndex = 0;
		}

		currentIndices.put(name, nextIndex);
	}
}
