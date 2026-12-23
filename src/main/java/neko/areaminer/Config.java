package neko.areaminer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** All settings, stored in config/area-miner.json. Lists hold block ids, or tags written as "#id". */
public final class Config {
	public static final double MAX_BOOST = 10;
	public static final int MAX_FALL_LIMIT = 20;
	public static final double MAX_LEAVE_HEARTS = 9.5;

	private static final Logger LOGGER = LoggerFactory.getLogger("Area Miner");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("area-miner.json");
	private static Config instance = load();

	public boolean collectBlocks = true;
	public boolean askBeforeBuilds = true;
	public int maxFallHeight = 3;
	public boolean alwaysTrident = false;
	public double tridentBoost = 1;
	public boolean leaveOnTotemPop = false;
	/** 0 is off. */
	public double leaveAtHearts = 0;
	public boolean noFallDamage = false;
	public boolean freeCamera = false;
	public boolean protectTools = true;
	public List<String> scaffoldBlocks = new ArrayList<>(List.of("minecraft:cobblestone", "minecraft:dirt",
			"minecraft:netherrack", "minecraft:cobbled_deepslate"));
	public List<String> protectedBlocks = new ArrayList<>(List.of(
			"minecraft:chest", "minecraft:trapped_chest", "minecraft:ender_chest", "#minecraft:copper_chests",
			"minecraft:barrel", "#minecraft:shulker_boxes", "minecraft:hopper", "minecraft:dropper",
			"minecraft:dispenser", "minecraft:crafter", "minecraft:brewing_stand", "minecraft:chiseled_bookshelf",
			"#minecraft:wooden_shelves", "minecraft:decorated_pot", "minecraft:jukebox", "minecraft:lectern",
			"minecraft:spawner", "minecraft:trial_spawner", "minecraft:vault", "#minecraft:beds",
			"minecraft:furnace", "minecraft:blast_furnace", "minecraft:smoker", "minecraft:crafting_table",
			"minecraft:enchanting_table", "#minecraft:anvil", "#minecraft:all_signs", "minecraft:nether_portal",
			"minecraft:end_portal", "minecraft:end_gateway", "minecraft:end_portal_frame"));

	private transient Set<Block> protectedCache;

	private Config() {
	}

	public static Config get() {
		return instance;
	}

	private static Config load() {
		if (Files.exists(FILE)) {
			try {
				Config loaded = GSON.fromJson(Files.readString(FILE), Config.class);
				if (loaded != null) {
					loaded.sanitize();
					return loaded;
				}
			} catch (IOException | JsonParseException e) {
				LOGGER.error("Could not read {}; keeping it as .broken and using the defaults", FILE, e);
				try {
					Files.move(FILE, FILE.resolveSibling("area-miner.json.broken"), StandardCopyOption.REPLACE_EXISTING);
				} catch (IOException moveError) {
					LOGGER.error("Could not set the broken file aside", moveError);
				}
			}
		}
		return new Config();
	}

	private void sanitize() {
		Config defaults = new Config();
		scaffoldBlocks = scaffoldBlocks == null ? defaults.scaffoldBlocks : new ArrayList<>(scaffoldBlocks);
		protectedBlocks = protectedBlocks == null ? defaults.protectedBlocks : new ArrayList<>(protectedBlocks);
		scaffoldBlocks.removeIf(s -> !isValidEntry(s, true));
		protectedBlocks.removeIf(s -> !isValidEntry(s, false));
		maxFallHeight = Math.clamp(maxFallHeight, 1, MAX_FALL_LIMIT);
		leaveAtHearts = Double.isFinite(leaveAtHearts) ? Math.clamp(leaveAtHearts, 0, MAX_LEAVE_HEARTS) : 0;
		tridentBoost = Double.isFinite(tridentBoost) ? Math.clamp(tridentBoost, 1, MAX_BOOST) : 1;
	}

	public void save() {
		protectedCache = null;
		try {
			Files.createDirectories(FILE.getParent());
			Path temp = FILE.resolveSibling("area-miner.json.tmp");
			Files.writeString(temp, GSON.toJson(this));
			Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			LOGGER.error("Could not save {}", FILE, e);
		}
	}

	/** Turns "chest" into "minecraft:chest". Null if it names no block, or none that may be used here. */
	public static String normalize(String text, boolean scaffold) {
		String entry = text.trim().toLowerCase(java.util.Locale.ROOT);
		boolean tag = entry.startsWith("#");
		Identifier id = Identifier.tryParse(tag ? entry.substring(1) : entry);
		return id != null && isValidEntry((tag ? "#" : "") + id, scaffold) ? (tag ? "#" : "") + id : null;
	}

	private static boolean isValidEntry(String entry, boolean scaffold) {
		if (entry == null) {
			return false;
		}
		if (entry.startsWith("#")) {
			return !scaffold && Identifier.tryParse(entry.substring(1)) != null;
		}
		Identifier id = Identifier.tryParse(entry);
		if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
			return false;
		}
		Block block = BuiltInRegistries.BLOCK.getValue(id);
		// Scaffold blocks have to stay where they are put and carry the player.
		return !scaffold || block.asItem() instanceof BlockItem && !(block instanceof FallingBlock)
				&& block.defaultBlockState().isSolidRender();
	}

	public List<Item> scaffoldItems() {
		return scaffoldBlocks.stream().map(s -> BuiltInRegistries.BLOCK.getValue(Identifier.parse(s)).asItem()).toList();
	}

	public Set<Block> protectedSet() {
		if (protectedCache == null) {
			Set<Block> result = new HashSet<>();
			for (String entry : protectedBlocks) {
				if (entry.startsWith("#")) {
					BuiltInRegistries.BLOCK.getTagOrEmpty(TagKey.create(Registries.BLOCK, Identifier.parse(entry.substring(1))))
							.forEach(holder -> result.add(holder.value()));
				} else {
					result.add(BuiltInRegistries.BLOCK.getValue(Identifier.parse(entry)));
				}
			}
			result.remove(Blocks.AIR);
			protectedCache = result;
		}
		return protectedCache;
	}

	/** Tags are only known once a world is loaded, so look them up again. */
	public void refreshTags() {
		protectedCache = null;
	}

	/** Adds or removes the block type. Returns true if it is protected afterwards. */
	public boolean toggleProtected(Block block) {
		String id = BuiltInRegistries.BLOCK.getKey(block).toString();
		boolean nowProtected = !protectedBlocks.remove(id);
		if (nowProtected) {
			protectedBlocks.add(id);
		}
		save();
		return nowProtected || protectedSet().contains(block);
	}
}
