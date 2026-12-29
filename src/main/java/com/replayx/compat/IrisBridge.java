package com.replayx.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

/**
 * Safe reflection bridge to Iris Shaders (verified against Iris 1.11.4+mc26.2).
 * Never crashes if Iris is not installed, while exposing real shader controls when loaded.
 */
public final class IrisBridge {
	private static final Logger LOGGER = LoggerFactory.getLogger("replayx");

	private static Boolean loadedCache = null;
	private static Object irisApiInstance = null;
	private static Method mIsShaderPackInUse = null;
	private static Method mOpenMainScreen = null;
	private static Method mGetConfig = null;
	private static Method mAreShadersEnabled = null;
	private static Method mSetShadersEnabled = null;
	private static Method mGetCurrentPackName = null;
	private static Method mReload = null;
	private static Method mToggleShaders = null;
	private static Method mGetShaderpacksDir = null;
	private static Method mGetIrisConfig = null;
	private static Method mSetShaderPackName = null;
	private static Method mGetShaderPackName = null;
	private static Method mConfigSave = null;

	private IrisBridge() {
	}

	public static boolean isIrisLoaded() {
		if (loadedCache != null) return loadedCache;
		boolean modPresent = FabricLoader.getInstance().isModLoaded("iris");
		if (!modPresent) {
			loadedCache = false;
			return false;
		}
		try {
			Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			Method getInstance = apiClass.getMethod("getInstance");
			irisApiInstance = getInstance.invoke(null);
			mIsShaderPackInUse = apiClass.getMethod("isShaderPackInUse");
			mOpenMainScreen = apiClass.getMethod("openMainIrisScreenObj", Object.class);
			mGetConfig = apiClass.getMethod("getConfig");

			Class<?> cfgClass = Class.forName("net.irisshaders.iris.api.v0.IrisApiConfig");
			mAreShadersEnabled = cfgClass.getMethod("areShadersEnabled");
			mSetShadersEnabled = cfgClass.getMethod("setShadersEnabledAndApply", boolean.class);

			Class<?> irisClass = Class.forName("net.irisshaders.iris.Iris");
			try { mGetCurrentPackName = irisClass.getMethod("getCurrentPackName"); } catch (NoSuchMethodException ignored) {}
			try { mReload = irisClass.getMethod("reload"); } catch (NoSuchMethodException ignored) {}
			try { mToggleShaders = irisClass.getMethod("toggleShaders", Minecraft.class, boolean.class); } catch (NoSuchMethodException ignored) {}
			try { mGetShaderpacksDir = irisClass.getMethod("getShaderpacksDirectory"); } catch (NoSuchMethodException ignored) {}
			try { mGetIrisConfig = irisClass.getMethod("getIrisConfig"); } catch (NoSuchMethodException ignored) {}
			if (mGetIrisConfig != null) {
				try {
					Object cfgObj = mGetIrisConfig.invoke(null);
					if (cfgObj != null) {
						mSetShaderPackName = cfgObj.getClass().getMethod("setShaderPackName", String.class);
						mGetShaderPackName = cfgObj.getClass().getMethod("getShaderPackName");
						mConfigSave = cfgObj.getClass().getMethod("save");
					}
				} catch (Throwable ignored) {}
			}

			loadedCache = (irisApiInstance != null);
		} catch (Throwable t) {
			LOGGER.warn("Iris detected but API bridge failed to initialize", t);
			loadedCache = false;
		}
		return loadedCache;
	}

	public static boolean areShadersEnabled() {
		if (!isIrisLoaded()) return false;
		try {
			Object cfg = mGetConfig.invoke(irisApiInstance);
			return cfg != null && Boolean.TRUE.equals(mAreShadersEnabled.invoke(cfg));
		} catch (Throwable t) {
			return false;
		}
	}

	/**
	 * True when an Iris shader pipeline is rendering, or (before a world is loaded, e.g. on the
	 * main menu) when Iris is enabled with a real pack configured for the upcoming world.
	 */
	public static boolean isShaderPackInUse() {
		if (!isIrisLoaded()) return false;
		try {
			if (Boolean.TRUE.equals(mIsShaderPackInUse.invoke(irisApiInstance))) return true;
			// Iris only creates its rendering pipeline while a world is loaded; on the main menu
			// check the saved configuration so "Require Shaders" and status UI remain accurate.
			Minecraft mc = Minecraft.getInstance();
			if (mc != null && mc.level == null) return hasConfiguredPack();
		} catch (Throwable t) {
			return false;
		}
		return false;
	}

	/** True only when a live Iris shader pipeline is active in the loaded world. */
	public static boolean hasActiveShaderPipeline() {
		if (!isIrisLoaded()) return false;
		try {
			return Boolean.TRUE.equals(mIsShaderPackInUse.invoke(irisApiInstance));
		} catch (Throwable t) {
			return false;
		}
	}

	public static boolean hasConfiguredPack() {
		String name = getConfiguredPackName();
		return areShadersEnabled() && !name.isEmpty() && !"(none)".equalsIgnoreCase(name)
				&& !"none".equalsIgnoreCase(name) && !"off".equalsIgnoreCase(name);
	}

	public static String getConfiguredPackName() {
		if (!isIrisLoaded() || mGetIrisConfig == null || mGetShaderPackName == null) return "";
		try {
			Object cfg = mGetIrisConfig.invoke(null);
			if (cfg == null) return "";
			Object res = mGetShaderPackName.invoke(cfg);
			if (res instanceof java.util.Optional<?> opt) return opt.isPresent() ? String.valueOf(opt.get()).trim() : "";
			return res != null ? res.toString().trim() : "";
		} catch (Throwable t) {
			return "";
		}
	}

	public static String getCurrentPackName() {
		if (!isIrisLoaded() || mGetCurrentPackName == null) return "None";
		try {
			Object res = mGetCurrentPackName.invoke(null);
			String name = res != null ? res.toString() : "";
			return name.isEmpty() ? "None" : name;
		} catch (Throwable t) {
			return "None";
		}
	}

	public static boolean setShadersEnabled(boolean enabled) {
		if (!isIrisLoaded()) return false;
		try {
			Object cfg = mGetConfig.invoke(irisApiInstance);
			if (cfg != null) {
				mSetShadersEnabled.invoke(cfg, enabled);
				return true;
			}
			if (mToggleShaders != null) {
				mToggleShaders.invoke(null, Minecraft.getInstance(), enabled);
				return true;
			}
		} catch (Throwable t) {
			LOGGER.warn("Failed to set Iris shader state={}", enabled, t);
		}
		return false;
	}

	/**
	 * Selects an installed shader pack by file name and reloads Iris so the new shaders
	 * become active for both live replay preview and exported MP4 frames.
	 */
	public static boolean setShaderPack(String packName) {
		if (!isIrisLoaded() || mGetIrisConfig == null || mSetShaderPackName == null || mConfigSave == null) {
			return false;
		}
		try {
			Object cfg = mGetIrisConfig.invoke(null);
			if (cfg == null) return false;
			mSetShaderPackName.invoke(cfg, packName == null ? "(none)" : packName);
			mConfigSave.invoke(cfg);
			setShadersEnabled(true);
			return reloadShaders();
		} catch (Throwable t) {
			LOGGER.warn("Failed to select Iris shader pack {}", packName, t);
			return false;
		}
	}

	public static boolean reloadShaders() {
		if (!isIrisLoaded() || mReload == null) return false;
		try {
			mReload.invoke(null);
			return true;
		} catch (Throwable t) {
			LOGGER.warn("Failed to reload Iris shaders", t);
			return false;
		}
	}

	public static boolean openShaderPackScreen(Screen parent) {
		if (!isIrisLoaded() || mOpenMainScreen == null) return false;
		try {
			Object screenObj = mOpenMainScreen.invoke(irisApiInstance, parent);
			if (screenObj instanceof Screen s) {
				Minecraft.getInstance().gui.setScreen(s);
				return true;
			}
		} catch (Throwable t) {
			LOGGER.warn("Failed to open Iris ShaderPackScreen", t);
		}
		return false;
	}

	public static List<String> listAvailableShaderPacks(Path gameDir) {
		List<String> packs = new ArrayList<>();
		Path dir = null;
		if (isIrisLoaded() && mGetShaderpacksDir != null) {
			try {
				Object p = mGetShaderpacksDir.invoke(null);
				if (p instanceof Path path) dir = path;
			} catch (Throwable ignored) {}
		}
		if (dir == null) {
			dir = gameDir.resolve("shaderpacks");
		}
		if (!Files.isDirectory(dir)) return packs;
		try (Stream<Path> s = Files.list(dir)) {
			s.forEach(p -> {
				String n = p.getFileName().toString();
				if (Files.isDirectory(p) || n.toLowerCase().endsWith(".zip")) {
					packs.add(n);
				}
			});
		} catch (Exception ignored) {}
		packs.sort(String::compareToIgnoreCase);
		return packs;
	}

	public static List<String> getActiveResourcePacks() {
		try {
			Collection<String> ids = Minecraft.getInstance().getResourcePackRepository().getSelectedIds();
			return new ArrayList<>(ids);
		} catch (Throwable t) {
			return List.of("vanilla");
		}
	}

	public static String statusSummary() {
		if (!isIrisLoaded()) return "Iris not installed";
		if (hasActiveShaderPipeline()) return "Active: " + getCurrentPackName();
		if (hasConfiguredPack()) return "Ready: " + getConfiguredPackName();
		if (areShadersEnabled()) return "Enabled (no pack selected)";
		return "Disabled (" + getCurrentPackName() + ")";
	}
}
