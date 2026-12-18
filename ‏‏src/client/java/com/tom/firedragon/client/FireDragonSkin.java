package com.tom.firedragon.client;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EnderDragonRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

import com.tom.firedragon.FireDragonMod;

/**
 * Builds the Fire Dragon's look from the game's own Ender Dragon textures.
 *
 * <p>No Mojang texture is shipped in this mod. The first time a Fire Dragon is drawn, the
 * vanilla dragon textures are read from the player's game, recolored with
 * {@link DragonPalette} (black → green, gray → gold, purple → red) and uploaded as new textures.
 * While the vanilla Ender Dragon renderer draws a Fire Dragon, every draw call that uses a
 * dragon texture is pointed at the recolored copy instead. Everything else (model, wings,
 * animation, death effect) is the untouched vanilla renderer, so it looks exactly like the
 * Ender Dragon apart from the colors.
 *
 * <p>If anything here fails on a future Minecraft version the dragon simply keeps the vanilla
 * colors instead of crashing the game.
 */
public final class FireDragonSkin {
	/** vanilla dragon texture → recolored texture */
	private static final Map<Identifier, Identifier> TEXTURES = new LinkedHashMap<>();
	/** vanilla render type → same render type using the recolored texture */
	private static final Map<RenderType, RenderType> RENDER_TYPES = new IdentityHashMap<>();
	private static final Map<String, RenderType> RENDER_TYPES_BY_NAME = new HashMap<>();

	private static boolean initialized;
	private static boolean ready;

	private FireDragonSkin() {
	}

	/** Returns a collector that forwards everything to {@code collector}, with dragon textures swapped. */
	public static SubmitNodeCollector recolor(SubmitNodeCollector collector) {
		if (!ensureReady()) {
			return collector;
		}

		return wrap(collector, SubmitNodeCollector.class);
	}

	// ------------------------------------------------------------------ swapping

	private static <T> T wrap(T delegate, Class<T> type) {
		InvocationHandler handler = (proxy, method, args) -> {
			if (method.getDeclaringClass() == Object.class) {
				return switch (method.getName()) {
					case "equals" -> proxy == args[0];
					case "hashCode" -> System.identityHashCode(proxy);
					case "toString" -> "FireDragonSkin[" + delegate + "]";
					default -> invoke(method, delegate, args);
				};
			}

			if (args != null) {
				for (int i = 0; i < args.length; i++) {
					args[i] = swap(args[i]);
				}
			}

			Object result = invoke(method, delegate, args);

			// order(int) hands out another collector: keep swapping on that one too.
			if (result == delegate) {
				return proxy;
			}

			if (result instanceof OrderedSubmitNodeCollector ordered && method.getReturnType() == OrderedSubmitNodeCollector.class) {
				return wrap(ordered, OrderedSubmitNodeCollector.class);
			}

			if (result instanceof SubmitNodeCollector full && method.getReturnType() == SubmitNodeCollector.class) {
				return wrap(full, SubmitNodeCollector.class);
			}

			return result;
		};

		return type.cast(Proxy.newProxyInstance(FireDragonSkin.class.getClassLoader(), new Class<?>[] {type}, handler));
	}

	private static Object invoke(Method method, Object target, Object[] args) throws Throwable {
		try {
			return method.invoke(target, args);
		} catch (InvocationTargetException e) {
			throw e.getCause();
		}
	}

	private static Object swap(Object argument) {
		if (argument instanceof RenderType renderType) {
			RenderType replacement = RENDER_TYPES.get(renderType);

			if (replacement == null && !RENDER_TYPES_BY_NAME.isEmpty()) {
				replacement = RENDER_TYPES_BY_NAME.get(renderType.toString());
			}

			return replacement != null ? replacement : argument;
		}

		if (argument instanceof Identifier texture) {
			return TEXTURES.getOrDefault(texture, texture);
		}

		return argument;
	}

	// ------------------------------------------------------------------ setup

	private static boolean ensureReady() {
		if (initialized) {
			return ready;
		}

		initialized = true;

		try {
			Minecraft minecraft = Minecraft.getInstance();

			for (Identifier vanilla : vanillaDragonTextures()) {
				String path = vanilla.getPath();

				if (path.contains("exploding") || path.contains("beam") || path.contains("crystal") || path.contains("fireball")) {
					continue;
				}

				boolean eyes = path.contains("eyes");
				NativeImage image = readImage(minecraft, vanilla);

				if (image == null) {
					continue;
				}

				for (int y = 0; y < image.getHeight(); y++) {
					for (int x = 0; x < image.getWidth(); x++) {
						int pixel = image.getPixel(x, y);
						image.setPixel(x, y, eyes ? DragonPalette.eyes(pixel) : DragonPalette.body(pixel));
					}
				}

				Identifier recolored = FireDragonMod.id("dynamic/" + (eyes ? "fire_dragon_eyes" : "fire_dragon") + TEXTURES.size());
				minecraft.getTextureManager().register(recolored, new DynamicTexture(recolored::toString, image));
				TEXTURES.put(vanilla, recolored);
			}

			if (TEXTURES.isEmpty()) {
				FireDragonMod.LOGGER.warn("Could not find the Ender Dragon textures; the Fire Dragon keeps vanilla colors.");
				return ready = false;
			}

			buildRenderTypeTable();
			FireDragonMod.LOGGER.info("Fire Dragon skin ready: {} textures, {} render types.", TEXTURES.size(), RENDER_TYPES.size());
			ready = true;
		} catch (Throwable t) {
			FireDragonMod.LOGGER.error("Could not build the Fire Dragon skin; it keeps vanilla colors.", t);
			ready = false;
		}

		return ready;
	}

	/** Reads the texture locations straight out of the vanilla renderer, so renamed files are picked up. */
	private static List<Identifier> vanillaDragonTextures() {
		List<Identifier> textures = new ArrayList<>();

		for (Field field : EnderDragonRenderer.class.getDeclaredFields()) {
			if (Modifier.isStatic(field.getModifiers()) && field.getType() == Identifier.class) {
				try {
					field.setAccessible(true);
					Identifier texture = (Identifier) field.get(null);

					if (texture != null && !textures.contains(texture)) {
						textures.add(texture);
					}
				} catch (ReflectiveOperationException | RuntimeException ignored) {
					// fall back to the known paths below
				}
			}
		}

		if (textures.isEmpty()) {
			textures.add(Identifier.withDefaultNamespace("textures/entity/enderdragon/dragon.png"));
			textures.add(Identifier.withDefaultNamespace("textures/entity/enderdragon/dragon_eyes.png"));
		}

		return textures;
	}

	private static NativeImage readImage(Minecraft minecraft, Identifier texture) {
		Optional<Resource> resource = minecraft.getResourceManager().getResource(texture);

		if (resource.isEmpty()) {
			return null;
		}

		try (InputStream stream = resource.get().open()) {
			return NativeImage.read(stream);
		} catch (Exception e) {
			FireDragonMod.LOGGER.warn("Could not read {}", texture, e);
			return null;
		}
	}

	/**
	 * For every render-type factory that takes a texture (cutout, decal, eyes, ...), pair
	 * "factory(vanilla texture)" with "factory(recolored texture)". Whichever ones the
	 * vanilla renderer uses are then found by lookup while it draws.
	 */
	private static void buildRenderTypeTable() {
		for (Method method : RenderTypes.class.getMethods()) {
			if (!Modifier.isStatic(method.getModifiers()) || !RenderType.class.isAssignableFrom(method.getReturnType())) {
				continue;
			}

			Class<?>[] parameters = method.getParameterTypes();

			if (parameters.length == 1 && parameters[0] == Identifier.class) {
				addPairs(texture -> call(method, texture));
			} else if (parameters.length == 2 && parameters[0] == Identifier.class && parameters[1] == boolean.class) {
				addPairs(texture -> call(method, texture, true));
				addPairs(texture -> call(method, texture, false));
			}
		}
	}

	private static RenderType call(Method method, Object... args) {
		try {
			return (RenderType) method.invoke(null, args);
		} catch (ReflectiveOperationException | RuntimeException e) {
			return null;
		}
	}

	private static void addPairs(Function<Identifier, RenderType> factory) {
		for (Map.Entry<Identifier, Identifier> entry : TEXTURES.entrySet()) {
			RenderType vanilla = factory.apply(entry.getKey());
			RenderType recolored = factory.apply(entry.getValue());

			if (vanilla == null || recolored == null) {
				continue;
			}

			RENDER_TYPES.putIfAbsent(vanilla, recolored);
			String name = vanilla.toString();

			// Only match by name when the name really names the dragon texture.
			if (name.contains(entry.getKey().getPath())) {
				RENDER_TYPES_BY_NAME.putIfAbsent(name, recolored);
			}
		}
	}
}
