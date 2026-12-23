package neko.areaminer;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Plays the mod in a real client and world. Scenarios are picked with -Dareaminer.scenarios=a,b,c
 * and -Dareaminer.pace=50 sets the milliseconds per tick (50 is normal game speed).
 */
public final class AreaMinerTest implements FabricClientGameTest {
	private static final int PACE = Integer.getInteger("areaminer.pace", 15);
	private static final String PICKAXE = "diamond_pickaxe[enchantments={efficiency:5}]";
	private static final String SHOVEL = "diamond_shovel[enchantments={efficiency:5}]";

	private ClientGameTestContext context;
	private TestSingleplayerContext world;
	private Minecraft client;
	private boolean worldLeft;
	private TestServerContext dedicatedServer;
	private float lowestHealth = 20;

	private interface Scenario {
		void run();
	}

	@Override
	public void runTest(ClientGameTestContext ctx) {
		context = ctx;
		Map<String, Scenario> all = new LinkedHashMap<>();
		all.put("flat", this::flat);
		all.put("controls", this::controls);
		all.put("hole", this::hole);
		all.put("thinfloor", this::thinFloor);
		all.put("lava", this::lava);
		all.put("nofiller", this::lavaWithoutFiller);
		all.put("water", this::water);
		all.put("gravel", this::gravel);
		all.put("mobs", this::mobs);
		all.put("creeper", this::creeper);
		all.put("skeleton", this::skeleton);
		all.put("weak", this::weak);
		all.put("full", this::fullInventory);
		all.put("worn", this::wornTool);
		all.put("hungry", this::hungry);
		all.put("buried", this::buried);
		all.put("nocollect", this::noCollect);
		all.put("protected", this::protectedBlocks);
		all.put("builds", this::builds);
		all.put("gap", this::gap);
		all.put("lavalake", this::lavaLake);
		all.put("noblocks", this::noBlocks);
		all.put("ravine", this::ravine);
		all.put("diagonal", this::diagonal);
		all.put("upward", this::upward);
		all.put("falldamage", this::fallDamage);
		all.put("rescue", this::rescue);
		all.put("nofall", this::noFall);
		all.put("toolbreak", this::toolBreak);
		all.put("freecam", this::freecam);
		all.put("trident", this::trident);
		all.put("settings", this::settings);
		all.put("lan", this::lan);
		// These end the world, so only one of them can run, and last.
		all.put("totem", this::totem);
		all.put("lowhealth", this::lowHealth);
		String wanted = System.getProperty("areaminer.scenarios", "");
		List<String> failed = new ArrayList<>();
		boolean singleplayer = !wanted.equals("dedicated");
		if (singleplayer) {
			TestSingleplayerContext w = ctx.worldBuilder().create();
			world = w;
			ctx.runOnClient(mc -> {
				client = mc;
				mc.options.enableVsync().set(false);
				mc.options.framerateLimit().set(260);
				mc.options.renderDistance().set(5);
				mc.options.pauseOnLostFocus = false;
			});
			w.getClientWorld().waitForChunksRender();
			for (Map.Entry<String, Scenario> e : all.entrySet()) {
				if (!wanted.isEmpty() && !List.of(wanted.split(",")).contains(e.getKey())) {
					continue;
				}
				long start = System.currentTimeMillis();
				try {
					reset();
					e.getValue().run();
					log("PASS " + e.getKey() + " (" + (System.currentTimeMillis() - start) / 1000 + "s, lowest health " + lowestHealth + ")");
				} catch (AssertionError | RuntimeException error) {
					failed.add(e.getKey());
					log("FAIL " + e.getKey() + ": " + error + " | " + (client.player == null ? "no world" : status()));
					ctx.takeScreenshot("fail-" + e.getKey());
				}
				ctx.runOnClient(mc -> AreaMinerClient.MINER.clearSelection());
			}
			if (!worldLeft) {
				w.close();
			}
		}
		if (List.of(wanted.split(",")).contains("dedicated")) {
			try {
				dedicated();
				log("PASS dedicated");
			} catch (AssertionError | RuntimeException error) {
				failed.add("dedicated");
				log("FAIL dedicated: " + error);
				ctx.takeScreenshot("fail-dedicated");
			}
		}
		if (!failed.isEmpty()) {
			throw new AssertionError("Failed scenarios: " + failed);
		}
	}

	// ---- Scenarios ----

	private void flat() {
		cmd("fill -4 60 -4 4 60 4 dirt");
		kit(PICKAXE, SHOVEL);
		tp(-7, 61, 0);
		select(-3, 58, -3, 3, 60, 3);
		start();
		tick(40);
		context.takeScreenshot("cube");
		finish(8000);
		assertCleared();
		assertMessage("Done!");
		int cobble = count("cobblestone");
		check(cobble >= 85, "most drops collected, got " + cobble + " of 98 cobblestone");
	}

	private void controls() {
		kit(PICKAXE, SHOVEL);
		tp(0, 61, 0);
		context.runOnClient(mc -> mc.player.setXRot(90));
		tick(2);
		context.getInput().pressKey(AreaMinerClient.MENU_KEY);
		context.waitForScreen(MenuScreen.class);
		context.clickScreenButton("Set Corner 1");
		check(new BlockPos(0, 60, 0).equals(selection().corner1), "corner 1 is the block looked at: " + selection().corner1);
		context.setScreen(() -> null);
		context.runOnClient(mc -> mc.player.setXRot(-90));
		tp(3, 61, 3);
		context.getInput().pressKey(AreaMinerClient.MENU_KEY);
		context.waitForScreen(MenuScreen.class);
		context.clickScreenButton("Set Corner 2");
		check(new BlockPos(3, 61, 3).equals(selection().corner2), "corner 2 is the block stood in: " + selection().corner2);
		context.clickScreenButton("Start");
		tick(30);
		context.takeScreenshot("menu");
		check(state() == Miner.State.RUNNING, "runs with the menu open");
		context.clickScreenButton("Pause");
		check(state() == Miner.State.PAUSED, "Pause button pauses");
		context.clickScreenButton("Start");
		context.setScreen(() -> null);
		tick(20);
		check(state() == Miner.State.RUNNING, "Start resumes");
		context.getInput().holdKeyFor(o -> o.keyUp, 2);
		check(state() == Miner.State.PAUSED, "movement key pauses");
		context.runOnClient(mc -> AreaMinerClient.MINER.start(mc));
		tick(10);
		context.getInput().pressKey(AreaMinerClient.STOP_KEY);
		tick(1);
		check(state() == Miner.State.IDLE, "stop key stops");
		context.getInput().pressKey(AreaMinerClient.MENU_KEY);
		context.waitForScreen(MenuScreen.class);
		context.clickScreenButton("Clear Selection");
		check(!selection().isComplete(), "selection cleared");
		context.setScreen(() -> null);
	}

	/** A 20 block deep shaft in the middle of the area. */
	private void hole() {
		cmd("fill -1 41 -1 2 60 2 air");
		kit(PICKAXE, SHOVEL, "cobblestone 64");
		tp(-7, 61, 0);
		select(-3, 58, -3, 4, 60, 4);
		start();
		finish(12000);
		assertCleared();
		assertUnhurt();
	}

	/** The whole area is a ceiling, two blocks thick, over a 15 block deep cavern. */
	private void thinFloor() {
		cmd("fill -4 43 -4 4 58 4 air");
		kit(PICKAXE, SHOVEL, "cobblestone 64");
		tp(0, 61, 0);
		select(-3, 59, -3, 3, 60, 3);
		start();
		finish(12000);
		assertCleared();
		assertUnhurt();
	}

	private void lava() {
		cmd("fill -2 59 -2 1 60 1 lava");         // lake inside the area
		cmd("fill 5 58 -1 6 59 1 lava");          // pocket right behind the border
		cmd("setblock -4 58 0 lava");             // enclosed source inside
		cmd("setblock 3 61 3 gravel");            // gravel plug holding back lava on top
		cmd("setblock 3 62 3 lava");
		cmd("fill 2 61 2 4 62 2 stone");
		cmd("fill 2 61 4 4 62 4 stone");
		cmd("fill 2 61 3 2 62 3 stone");
		cmd("fill 4 61 3 4 62 3 stone");
		kit(PICKAXE, SHOVEL, "cobblestone 64", "cooked_beef 16");
		tp(-7, 61, 0);
		select(-4, 57, -4, 4, 60, 4);
		start();
		finish(16000);
		assertUnhurt();
		assertCleared();
	}

	/** Lava, but the only blocks carried are valuable: they must stay in the inventory. */
	private void lavaWithoutFiller() {
		cmd("fill -4 57 -4 4 60 4 dirt_path");
		cmd("fill -4 57 -4 4 60 4 diamond_ore");
		cmd("fill -1 60 -1 1 60 1 lava");
		kit(PICKAXE, SHOVEL, "diamond_block 10", "gold_block 10");
		tp(-7, 61, 0);
		select(-3, 60, -3, 3, 60, 3);
		start();
		finish(12000);
		assertUnhurt();
		check(count("diamond_block") == 10 && count("gold_block") == 10, "valuable blocks were not placed");
		check(message().contains("throwaway") || message().contains("sealed"), "reports the lava: " + message());
	}

	private void water() {
		cmd("fill -2 58 -2 2 60 2 water");
		kit(PICKAXE, SHOVEL, "cobblestone 64");
		tp(-7, 61, 0);
		select(-3, 58, -3, 3, 60, 3);
		start();
		finish(16000);
		assertCleared();
		assertUnhurt();
	}

	private void gravel() {
		cmd("fill -3 58 -3 3 60 3 gravel");
		cmd("fill 4 61 -3 4 66 3 stone");
		cmd("fill 3 61 -1 3 66 1 gravel");        // columns standing on the area
		cmd("fill -3 57 -3 -1 57 -1 air");        // gravel hanging over a cavity
		cmd("fill -3 45 -3 -1 56 -1 air");
		cmd("fill 0 57 0 3 57 3 sand");
		kit(PICKAXE, SHOVEL, "cobblestone 64");
		tp(-7, 61, 0);
		select(-3, 57, -3, 3, 60, 3);
		start();
		finish(16000);
		assertCleared();
		assertUnhurt();
	}

	private void mobs() {
		cave();
		cmd("difficulty normal");
		kit(PICKAXE, SHOVEL, "diamond_sword", "cooked_beef 32", "cobblestone 32");
		armor();
		cmd("summon cow 2 57 1");
		cmd("summon villager -2 57 1 {NoAI:1b}");
		cmd("summon wolf 2 57 -1 {Tame:1b,Sitting:1b}");
		tp(0, 57, 0);
		select(-4, 55, -4, 4, 56, 4);
		start();
		tick(40);
		cmd("summon zombie 6 57 6");
		cmd("summon zombie -6 57 6");
		cmd("summon spider 6 57 -6");
		tick(200);
		cmd("summon zombie 6 57 0");
		cmd("summon husk -6 57 -6");
		finish(16000);
		check(entities("cow") == 1 && entities("villager") == 1 && entities("wolf") == 1, "passive mobs and pets are alive");
		check(minHealthOf(e -> e.getType().toShortString().matches("cow|villager|wolf")) >= 8, "nobody innocent was hit");
		check(entities("zombie") + entities("husk") == 0, "zombies were killed");
		assertCleared();
	}

	private void creeper() {
		cave();
		cmd("difficulty normal");
		kit(PICKAXE, SHOVEL, "iron_sword", "cooked_beef 32", "cobblestone 32");
		armor();
		tp(0, 57, 0);
		select(-3, 55, -3, 3, 56, 3);
		start();
		tick(20);
		cmd("summon creeper 7 57 0");
		tick(300);
		cmd("summon creeper -7 57 0");
		finish(16000);
		check(entities("creeper") == 0, "creepers are gone");
		check(lowestHealth > 10, "no creeper blew up in our face, lowest health " + lowestHealth);
		assertCleared();
	}

	private void skeleton() {
		cave();
		cmd("difficulty normal");
		kit(PICKAXE, SHOVEL, "iron_sword", "cooked_beef 32", "cobblestone 32");
		armor();
		tp(0, 57, 0);
		// One skeleton in the open, one behind a moat it cannot be reached across.
		cmd("fill 5 45 -8 5 56 8 air");
		cmd("fill 6 45 -8 6 56 8 air");
		select(-3, 55, -3, 3, 56, 3);
		start();
		tick(20);
		cmd("summon skeleton -7 57 0 {equipment:{mainhand:{id:bow},head:{id:iron_helmet}}}");
		cmd("summon skeleton 8 57 0 {equipment:{mainhand:{id:bow},head:{id:iron_helmet}}}");
		finish(16000);
		assertCleared();
	}

	/** Nearly dead with a zombie close by: has to survive, not win. */
	private void weak() {
		cave();
		cmd("difficulty normal");
		kit(PICKAXE, SHOVEL, "stone_sword", "cooked_beef 32");
		tp(0, 57, 0);
		cmd("damage @p 13 generic");
		tick(12);
		select(-2, 55, -2, 2, 56, 2);
		cmd("summon zombie 5 57 0");
		start();
		tick(20);
		finish(16000);
		assertCleared();
	}

	private void fullInventory() {
		kit(PICKAXE, SHOVEL);
		for (int i = 0; i < 33; i++) {
			cmd("give @p wooden_sword");
		}
		tp(-7, 61, 0);
		select(-3, 58, -3, 3, 60, 3);
		start();
		finish(8000);
		assertMessage("inventory is full");
		assertUnhurt();
		check(message().matches(".*Mined [1-9].*"), "mined until it was full: " + message());
	}

	private void wornTool() {
		cmd("setblock 0 60 0 bedrock");
		cmd("setblock 1 60 1 obsidian");
		kit("iron_pickaxe[damage=222]", "stone_pickaxe[damage=111]");
		tp(-7, 61, 0);
		select(-3, 58, -3, 3, 60, 3);
		start();
		finish(8000);
		assertMessage("no suitable tool");
		check(count("iron_pickaxe") == 1 && count("stone_pickaxe") == 1, "both tools survived");
	}

	private void hungry() {
		kit(PICKAXE, SHOVEL, "rotten_flesh 5", "bread 16");
		cmd("difficulty easy"); // peaceful refills the food bar
		cmd("gamemode survival @p");
		cmd("effect give @p hunger 60 255 true");
		for (int i = 0; i < 400 && client.player.getFoodData().getFoodLevel() > 10; i++) {
			tick(1);
		}
		cmd("effect clear @p");
		tick(2);
		int before = context.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel());
		check(before <= 14, "test setup made the player hungry: " + before);
		tp(-7, 61, 0);
		select(-2, 59, -2, 2, 60, 2);
		start();
		finish(8000);
		assertCleared();
		check(context.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel()) > 14, "ate");
		check(count("rotten_flesh") == 5, "did not eat rotten flesh");
	}

	/** The area is fully enclosed in rock: the player has to dig its way in. */
	private void buried() {
		kit(PICKAXE, SHOVEL, "cobblestone 32");
		tp(-9, 61, 0);
		select(-2, 52, -2, 1, 55, 1);
		start();
		finish(12000);
		assertCleared();
		assertUnhurt();
	}

	/** Full inventory and drops everywhere: neither may stop or distract the miner. */
	private void noCollect() {
		Config.get().collectBlocks = false;
		kit(PICKAXE, SHOVEL);
		for (int i = 0; i < 34; i++) {
			cmd("give @p wooden_sword");
		}
		tp(-7, 61, 0);
		select(-3, 59, -3, 3, 60, 3);
		start();
		for (int i = 0; i < 8000 && state() == Miner.State.RUNNING; i++) {
			tick(1);
			check(!AreaMinerClient.MINER.action().equals("Collecting drops"), "never walks to drops");
		}
		finish(400);
		assertCleared();
		assertMessage("Done!");
	}

	private void protectedBlocks() {
		cmd("setblock -3 60 -3 chest");
		cmd("item replace block -3 60 -3 container.0 with diamond 5");
		cmd("setblock 0 60 0 spawner");
		cmd("setblock 1 59 1 furnace");
		cmd("setblock 2 60 -2 crafting_table");
		cmd("setblock -2 60 2 enchanting_table");
		cmd("setblock 3 60 3 anvil");
		cmd("setblock 3 60 1 red_bed[part=head,facing=south] strict");
		cmd("setblock 3 60 0 red_bed[part=foot,facing=south] strict");
		cmd("setblock -1 61 -3 oak_sign");
		cmd("setblock -3 59 3 bedrock");
		cmd("fill 0 59 -2 0 60 -1 lava");
		cmd("fill -8 60 6 -5 64 6 obsidian");      // a lit portal; the selection touches its frame
		cmd("fill -7 61 6 -6 63 6 nether_portal");
		kit(PICKAXE, SHOVEL, "cobblestone 64");
		tp(-7, 61, 0);
		select(-5, 59, -3, 3, 61, 6);
		start();
		finish(16000);
		assertUnhurt();
		for (String kept : new String[]{"-3 60 -3 chest", "0 60 0 spawner", "1 59 1 furnace", "2 60 -2 crafting_table",
				"-2 60 2 enchanting_table", "3 60 3 anvil", "-1 61 -3 oak_sign", "3 59 3 stone", "3 60 0 red_bed", "-3 59 3 bedrock", "-5 60 6 obsidian", "-5 61 6 obsidian"}) {
			String[] p = kept.split(" ");
			BlockPos pos = new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
			check(blockAt(pos).equals("minecraft:" + p[3]), kept + " is still there: " + blockAt(pos));
			check(AreaMinerClient.MINER.skipped().containsKey(pos), kept + " is highlighted with a reason");
		}
		check(blockAt(new BlockPos(-6, 62, 6)).equals("minecraft:nether_portal"), "the portal is still lit");
		int left = Integer.parseInt(leftovers().split(" ")[0]);
		check(left == AreaMinerClient.MINER.skipped().keySet().stream().filter(p -> !blockAt(p).equals("minecraft:air")).count(),
				"everything else is gone: " + leftovers() + " " + AreaMinerClient.MINER.skipped());
		check(message().contains("protected block"), "the summary explains it: " + message());
		context.runOnClient(mc -> mc.player.setXRot(35));
		tick(5);
		context.takeScreenshot("skipped");
	}

	private void builds() {
		cmd("fill -2 60 -2 0 60 0 oak_planks");
		cmd("setblock 2 60 2 glass");
		kit(PICKAXE, SHOVEL);
		tp(-7, 61, 0);
		select(-3, 60, -3, 3, 60, 3);
		start();
		tick(3);
		context.waitForScreen(AskScreen.class);
		context.takeScreenshot("ask");
		check(state() == Miner.State.IDLE, "waits for the answer");
		context.clickScreenButton("Leave Them");
		tick(2);
		finish(8000);
		check(leftovers().startsWith("10 "), "only the build is left: " + leftovers());
		start();
		context.waitForScreen(AskScreen.class);
		context.clickScreenButton("Mine Them");
		tick(2);
		finish(8000);
		assertCleared();
	}

	/** Two platforms with a 9 block wide, 20 block deep gap. */
	private void gap() {
		cmd("fill -4 41 -14 4 60 14 air");
		kit(PICKAXE, SHOVEL, "cobblestone 32");
		tp(-7, 61, 0);
		select(5, 60, -1, 7, 60, 1);
		start();
		finishWatchingTools();
		assertCleared();
		assertUnhurt();
	}

	private void lavaLake() {
		cmd("fill -4 57 -14 4 60 14 lava");
		tick(20);
		kit(PICKAXE, SHOVEL, "cobblestone 32");
		tp(-7, 61, 0);
		select(6, 60, -1, 8, 60, 1);
		start();
		finish(12000);
		assertCleared();
		assertUnhurt();
	}

	private void noBlocks() {
		cmd("fill -4 41 -14 14 60 14 air");
		cmd("fill 5 60 -1 7 60 1 stone");
		kit(PICKAXE, SHOVEL, "cobblestone 3", "diamond_block 20");
		tp(-7, 61, 0);
		select(5, 60, -1, 7, 60, 1);
		start();
		finish(6000);
		assertUnhurt();
		assertMessage("scaffold blocks");
		check(client.player.getX() < -4, "stopped before the edge, x=" + client.player.getX());
		check(count("diamond_block") == 20, "valuable blocks were not placed");
	}

	/** A ravine runs through the middle of the area. */
	private void ravine() {
		cmd("fill -1 41 -14 2 60 14 air");
		kit(PICKAXE, SHOVEL, "cobblestone 32");
		tp(-7, 61, 0);
		select(-3, 59, -2, 4, 60, 2);
		start();
		finish(12000);
		assertCleared();
		assertUnhurt();
	}

	private void diagonal() {
		cmd("fill -14 41 -14 14 60 14 air");
		cmd("fill -9 60 -9 -6 60 -6 stone");
		cmd("fill 2 60 2 4 60 4 stone");
		kit(PICKAXE, SHOVEL, "cobblestone 48");
		tp(-8, 61, -8);
		select(3, 60, 3, 4, 60, 4);
		start();
		finish(6000);
		assertCleared();
		assertUnhurt();
		int placed = server().computeOnServer(server -> {
			int n = 0;
			for (BlockPos p : BlockPos.betweenClosed(-5, 60, -5, 1, 60, 1)) {
				n += server.overworld().getBlockState(p).isAir() ? 0 : 1;
			}
			return n;
		});
		check(placed >= 10 && placed <= 16, "bridged diagonally, blocks placed: " + placed);
	}

	private void upward() {
		cmd("fill -2 41 -14 14 60 14 air");
		cmd("fill 4 66 -1 6 66 1 stone");
		kit(PICKAXE, SHOVEL, "cobblestone 48");
		tp(-7, 61, 0);
		select(5, 66, -1, 6, 66, 1);
		start();
		finish(8000);
		assertCleared();
		assertUnhurt();
	}

	/** Compares the predicted damage with what the game really deals. */
	private void fallDamage() {
		String[] boots = {"iron_boots", "iron_boots[enchantments={feather_falling:4}]", "diamond_boots[enchantments={feather_falling:2,protection:3}]"};
		cmd("difficulty normal");
		for (String boot : boots) {
			for (int height : new int[]{3, 4, 7, 12}) {
				cmd("item replace entity @p armor.feet with " + boot);
				cmd("effect give @p instant_health 1 10 true");
				tp(0, 61, 0);
				tick(12);
				float before = client.player.getHealth();
				float predicted = Safety.fallDamage(client.player, height);
				cmd("tp @p 0.5 " + (61 + height) + " 0.5");
				tick(30);
				float real = before - client.player.getHealth();
				log("  " + boot + " from " + height + ": predicted " + predicted + ", real " + real);
				check(Math.abs(predicted - real) < 1.01, "prediction matches for " + boot + " from " + height + ": " + predicted + " vs " + real);
			}
		}
		cmd("clear @p");
	}

	private void rescue() {
		cmd("difficulty normal");
		kit(PICKAXE, SHOVEL, "water_bucket");
		tp(0, 61, 0);
		select(-3, 59, -3, 3, 60, 3);
		start();
		tick(30);
		cmd("tp @p 8.5 90 8.5");
		tick(60);
		check(client.player.isAlive() && lowestHealth >= 19, "water bucket saved a 29 block fall, lowest health " + lowestHealth);
		tick(20);
		check(count("water_bucket") == 1, "took the water back");
		context.runOnClient(mc -> AreaMinerClient.MINER.stop("Stopped."));

		cmd("clear @p");
		kit(PICKAXE, SHOVEL, "cobblestone 10");
		cmd("fill 0 41 0 8 60 8 air"); // 20 blocks deep; falls along the wall
		tp(-3, 61, 4);
		select(-6, 59, -3, -4, 60, 3);
		start();
		tick(10);
		cmd("tp @p 0.4 60.5 4.5");
		tick(60);
		check(client.player.isAlive() && lowestHealth >= 14, "a placed block broke the fall, lowest health " + lowestHealth);
	}

	private void noFall() {
		cmd("difficulty normal");
		Config.get().noFallDamage = true;
		tp(0, 61, 0);
		tick(12);
		lowestHealth = 20;
		cmd("tp @p 0.5 130 0.5");
		tick(100);
		check(client.player.onGround() && lowestHealth >= 20, "a 69 block fall does nothing, lowest health " + lowestHealth);
		Config.get().noFallDamage = false;
		cmd("tp @p 0.5 71 0.5");
		tick(40);
		check(lowestHealth < 20, "falls hurt again while the option is off");
	}

	private void freecam() {
		Config.get().freeCamera = true;
		kit(PICKAXE, SHOVEL);
		tp(-7, 61, 0);
		select(-3, 58, -3, 3, 60, 3);
		start();
		tick(20);
		Vec3 camera = context.computeOnClient(mc -> mc.gameRenderer.getMainCamera().position());
		check(camera.y - client.player.getY() > 5, "starts above the player: " + camera);
		context.takeScreenshot("freecam-above");
		context.runOnClient(mc -> Freecam.turn(400, -200));
		for (var key : List.of(client.options.keyDown, client.options.keyJump)) {
			context.getInput().holdKey(key);
		}
		for (int i = 0; i < 20; i++) {
			tick(1);
			check(state() == Miner.State.RUNNING, "movement keys do not stop the miner");
		}
		context.getInput().releaseKey(client.options.keyDown);
		context.getInput().releaseKey(client.options.keyJump);
		tick(2);
		Vec3 moved = context.computeOnClient(mc -> mc.gameRenderer.getMainCamera().position());
		check(moved.distanceTo(camera) > 8, "the camera flies: " + camera + " to " + moved);
		context.takeScreenshot("freecam-moved");
		// A key that is still held when mining ends must not move the player.
		context.getInput().holdKey(client.options.keyUp);
		for (int i = 0; i < 4000 && state() == Miner.State.RUNNING || state() == Miner.State.STOPPING; i++) {
			tick(1);
		}
		assertCleared();
		assertUnhurt();
		tick(2);
		Vec3 stopped = client.player.position();
		tick(20);
		check(client.player.position().distanceTo(stopped) < 0.1, "stays put while the key is still held");
		check(!Freecam.isActive(), "the view is back at the player");
		context.getInput().releaseKey(client.options.keyUp);
		tick(2);
		context.getInput().holdKeyFor(o -> o.keyUp, 10);
		check(client.player.position().distanceTo(stopped) > 0.3, "the player walks again");
	}

	private void lowHealth() {
		cmd("difficulty normal");
		tp(0, 61, 0);
		Config.get().leaveAtHearts = 3.5;
		cmd("damage @p 10 generic");
		tick(12);
		check(client.level != null, "stays with 5 hearts");
		Config.get().leaveAtHearts = 8;
		cmd("effect give @p instant_health 1 0 true");
		tick(12);
		check(client.level != null, "healing does not count");
		Config.get().leaveAtHearts = 3.5;
		cmd("damage @p " + (client.player.getHealth() - 6) + " generic");
		worldLeft = true;
		expectLeft();
	}

	/** Mining by hand, without the miner. */
	private void toolBreak() {
		cmd("fill 0 61 2 0 62 4 stone");
		kit("iron_pickaxe[damage=240]"); // 250 uses: 10 left
		cmd("gamemode survival @p");
		cmd("tp @p 0.5 61 0.5 0 0");
		tick(5);
		cmd("effect give @p haste 60 200 true");
		tick(3);
		mineAhead(20);
		int left = client.player.getMainHandItem().getMaxDamage() - client.player.getMainHandItem().getDamageValue();
		check(left == Inv.MIN_DURABILITY, "mined two blocks, then stopped with 8 uses left: " + left);
		check(!blockAt(new BlockPos(0, 62, 4)).equals("minecraft:air"), "the third block is still there");
		Config.get().protectTools = false;
		mineAhead(20);
		check(blockAt(new BlockPos(0, 62, 4)).equals("minecraft:air"), "mines on while the option is off");
	}

	/** What holding the attack key does; the key itself only counts while the window has the focus. */
	private void mineAhead(int ticks) {
		for (int i = 0; i < ticks; i++) {
			context.runOnClient(mc -> {
				if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit && !mc.level.getBlockState(hit.getBlockPos()).isAir()) {
					mc.gameMode.continueDestroyBlock(hit.getBlockPos(), hit.getDirection());
				}
			});
			tick(1);
		}
	}

	private void trident() {
		cmd("difficulty normal");
		check(launch() < 0.2, "riptide does nothing on dry land while the option is off");
		Config.get().alwaysTrident = true;
		double normal = launch();
		check(normal > 1.5, "launches on dry land, speed " + normal);
		for (double boost : new double[]{2.5, 5, 10}) {
			Config.get().tridentBoost = boost;
			double speed = launch();
			log("  boost x" + boost + ": speed " + speed + " (x1.0: " + normal + ")");
			check(speed > normal * boost * 0.7, "boost x" + boost + " is stronger: " + speed + " vs " + normal);
		}
		Config.get().tridentBoost = 1;
		for (String dimension : new String[]{"the_nether", "the_end"}) {
			cmd("execute in " + dimension + " run forceload add -16 -16 16 16");
			tick(60);
			cmd("execute in " + dimension + " run fill -8 99 -8 8 99 8 stone");
			cmd("execute in " + dimension + " run fill -8 100 -8 8 125 8 air");
			cmd("execute in " + dimension + " run tp @p 0.5 100 0.5");
			tick(60);
			double speed = launchHere();
			log("  " + dimension + ": speed " + speed);
			check(speed > 1.5, "works in " + dimension + ", speed " + speed);
			// In the air, right after the first launch.
			cmd("execute in " + dimension + " run tp @p 0.5 115 0.5");
			check(launchHere() > 1.5, "works in the air in " + dimension);
		}
		cmd("execute in overworld run tp @p 0 61 0");
		tick(60);
	}

	private double launch() {
		cmd("gamemode survival @p");
		cmd("effect give @p instant_health 1 10 true");
		cmd("effect give @p resistance 30 4 true");
		cmd("tp @p 0.5 61 0.5 0 -90");
		cmd("item replace entity @p weapon.mainhand with trident[enchantments={riptide:3}]");
		tick(20);
		return launchHere();
	}

	/** Charges and releases the trident; returns the highest upward speed. */
	private double launchHere() {
		cmd("item replace entity @p weapon.mainhand with trident[enchantments={riptide:3}]");
		cmd("effect give @p resistance 30 4 true");
		context.runOnClient(mc -> mc.player.setXRot(-90));
		tick(3);
		context.getInput().holdKeyFor(o -> o.keyUse, 14);
		double before = serverPosition().y;
		double fastest = client.player.getDeltaMovement().y;
		for (int i = 0; i < 10; i++) {
			tick(1);
			fastest = Math.max(fastest, client.player.getDeltaMovement().y);
		}
		Vec3 last = serverPosition();
		boolean hosted = dedicatedServer == null; // other servers may reject a launch
		check(!hosted || fastest < 0.5 || last.y - before > fastest, "the server moved too: " + before + " to " + last.y);
		check(!hosted || last.distanceTo(client.player.position()) < 8 + fastest * 2, "client and server agree: " + last + " / " + client.player.position());
		return fastest;
	}

	private Vec3 serverPosition() {
		return server().computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().position());
	}

	/** Clicks through every tab and checks that the file on disk follows. */
	private void settings() {
		tp(0, 61, 0);
		context.setScreen(MenuScreen::new);
		context.waitForScreen(MenuScreen.class);
		context.clickScreenButton("Collect Blocks: ON");
		check(!Config.get().collectBlocks, "collect toggle");
		context.clickScreenButton("Collect Blocks: OFF");
		for (String tab : new String[]{"Protected Blocks", "Trident", "Safety", "Miner"}) {
			context.clickScreenButton(tab);
			tick(3);
			context.takeScreenshot("tab-" + tab.replace(' ', '-').toLowerCase());
		}
		context.clickScreenButton("Scaffold");
		tick(3);
		context.takeScreenshot("tab-scaffold");
		context.clickScreenButton("Trident");
		context.clickScreenButton("Always Trident: OFF");
		context.clickScreenButton("Safety");
		context.clickScreenButton("Leave on Totem Pop: OFF");
		context.setScreen(() -> null);
		tick(1);
		try {
			String file = java.nio.file.Files.readString(net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("area-miner.json"));
			check(file.contains("\"alwaysTrident\": true") && file.contains("\"leaveOnTotemPop\": true"), "saved to disk: " + file);
		} catch (java.io.IOException e) {
			throw new AssertionError("settings file is missing", e);
		}
		check("minecraft:stone".equals(Config.normalize(" Stone ", true)), "accepts a scaffold block");
		check(Config.normalize("gravel", true) == null, "refuses falling scaffold blocks");
		check(Config.normalize("no_such_block", false) == null, "refuses unknown blocks");
		check("#minecraft:logs".equals(Config.normalize("#logs", false)), "accepts tags");
		// The keybind protects the block under the crosshair, and a second press undoes it.
		context.runOnClient(mc -> mc.player.setXRot(90));
		tick(2);
		context.getInput().pressKey(AreaMinerClient.PROTECT_KEY);
		tick(1);
		check(Config.get().protectedBlocks.contains("minecraft:stone"), "keybind protects");
		context.getInput().pressKey(AreaMinerClient.PROTECT_KEY);
		tick(1);
		check(!Config.get().protectedBlocks.contains("minecraft:stone"), "keybind unprotects");
	}

	private void lan() {
		boolean published = server().computeOnServer(s -> s.publishServer(GameType.SURVIVAL, true, 25599));
		check(published, "opened to LAN");
		Config.get().alwaysTrident = true;
		Config.get().tridentBoost = 3;
		double speed = launch();
		check(speed > 4, "trident works while hosting a LAN world, speed " + speed);
	}

	private void popTotem() {
		cmd("item replace entity @p weapon.offhand with totem_of_undying");
		tick(3);
		cmd("damage @p 100 generic");
	}

	private void totem() {
		cmd("difficulty normal");
		tp(0, 61, 0);
		popTotem();
		tick(10);
		check(client.level != null, "stays while the option is off");
		Config.get().leaveOnTotemPop = true;
		cmd("summon villager 3 61 0 {NoAI:1b}");
		tick(5);
		server().runOnServer(s -> s.overworld().getAllEntities().forEach(e -> {
			if (e.getType().toShortString().equals("villager")) {
				s.overworld().broadcastEntityEvent(e, (byte) 35);
			}
		}));
		tick(10);
		check(client.level != null, "ignores somebody else's totem");
		kit(PICKAXE);
		select(-2, 59, -2, 2, 60, 2);
		start();
		tick(5);
		worldLeft = true;
		popTotem();
		expectLeft();
	}

	private void expectLeft() {
		context.waitFor(mc -> mc.level == null && mc.screen instanceof DisconnectedScreen, 200);
		check(state() == Miner.State.IDLE, "the miner stopped");
		String text = context.computeOnClient(mc -> mc.screen.getNarrationMessage().getString());
		check(text.matches("(?s).*(Totem of Undying popped|health dropped to [23]\\.\\d hearts) at \\d\\d:\\d\\d:\\d\\d, at X -?\\d+, Y -?\\d+, Z -?\\d+.*"), "shows why, when and where: " + text);
		for (int i = 0; i < 40; i++) {
			context.waitTick();
		}
		check(context.computeOnClient(mc -> mc.level == null), "does not reconnect");
		context.takeScreenshot("totem");
		context.setScreen(net.minecraft.client.gui.screens.TitleScreen::new); // where the harness expects a test to end
	}

	/** Somebody else's server, which does not run the mod. */
	private void dedicated() {
		java.util.Properties properties = new java.util.Properties();
		properties.setProperty("online-mode", "false");
		properties.setProperty("spawn-protection", "0");
		try (TestDedicatedServerContext server = context.worldBuilder().createServer(properties)) {
			dedicatedServer = server;
			TestServerConnection connection = server.connect();
			connection.getClientWorld().waitForChunksRender();
			context.runOnClient(mc -> client = mc);
			reset();
			tp(0, 61, 0);
			kit(PICKAXE, SHOVEL);
			select(-2, 59, -2, 2, 60, 2);
			start();
			finish(8000);
			assertCleared();
			cmd("difficulty normal");
			Config.get().alwaysTrident = true;
			for (double boost : new double[]{1, 2, 2.5, 3, 10, 1}) {
				Config.get().tridentBoost = boost;
				double speed = launch();
				double height = serverPosition().y - 61;
				log("  dedicated x" + boost + ": client speed " + speed + ", height on the server " + height);
				check(boost > 2.5 || height > 5 * boost, "the server accepts x" + boost + ": " + height);
			}
			Config.get().alwaysTrident = false;
			check(launch() < 0.2, "nothing happens on dry land while the option is off");
			Config.get().alwaysTrident = true;
			context.setScreen(MenuScreen::new);
			context.clickScreenButton("Trident");
			tick(3);
			context.takeScreenshot("trident-server");
			context.clickScreenButton("Miner");
			context.setScreen(() -> null);
			cmd("effect clear @p");
			cmd("clear @p");
			Config.get().alwaysTrident = false;
			Config.get().noFallDamage = true;
			cmd("gamemode survival @p");
			for (int height : new int[]{3, 4, 5, 8, 10, 30, 58, 90, 200}) {
				tp(9, 61, 9);
				tick(12);
				lowestHealth = 20;
				cmd("tp @p 9.5 " + (61 + height) + " 9.5");
				tick(height < 60 ? 60 : 130);
				log("  dedicated fall from " + height + ": lowest health " + lowestHealth);
				check(client.player.onGround() && client.player.isAlive() && lowestHealth >= 20, "no damage from " + height + ": " + lowestHealth);
			}
			Config.get().noFallDamage = false;
			cmd("tp @p 9.5 71 9.5");
			tick(40);
			check(lowestHealth < 20, "the same fall hurts while the option is off: " + lowestHealth);
			cmd("effect give @p instant_health 1 10 true");
			tick(5);
			Config.get().leaveOnTotemPop = true;
			popTotem();
			expectLeft();
		}
	}

	// ---- Helpers ----

	private String blockAt(BlockPos pos) {
		return server().computeOnServer(s -> s.overworld().getBlockState(pos).getBlockHolder().getRegisteredName());
	}

	private void finishWatchingTools() {
		int bridging = 0;
		for (int i = 0; i < 6000 && state() == Miner.State.RUNNING; i++) {
			tick(1);
			bridging += AreaMinerClient.MINER.action().equals("Bridging") ? 1 : 0;
		}
		log("  ticks spent bridging: " + bridging);
		check(bridging > 0, "used the scaffold");
		check(client.player.getMainHandItem().getItem().toString().contains("pickaxe"), "switched back to the tool: " + client.player.getMainHandItem());
		finish(600);
	}

	/** Stone block from y=40 to y=60 with open sky, full health, empty inventory, no mobs. */
	private void reset() {
		Config c = Config.get();
		c.collectBlocks = true;
		c.askBeforeBuilds = true;
		c.maxFallHeight = 3;
		c.alwaysTrident = false;
		c.tridentBoost = 1;
		c.leaveOnTotemPop = false;
		c.noFallDamage = false;
		c.freeCamera = false;
		c.leaveAtHearts = 0;
		c.protectTools = true;
		cmd("gamemode creative @p");
		cmd("difficulty peaceful");
		cmd("gamerule spawn_mobs false");
		cmd("gamerule advance_time false");
		cmd("time set noon");
		cmd("tp @p 0 78 0");
		cmd("kill @e[type=!player]");
		cmd("fill -14 61 -14 14 76 14 air");
		cmd("fill -14 40 -14 14 60 14 stone");
		cmd("kill @e[type=item]");
		cmd("tp @p 0 61 0");
		cmd("clear @p");
		cmd("effect clear @p");
		cmd("effect give @p instant_health 1 10 true");
		cmd("effect give @p saturation 1 20 true");
		tick(20);
		cmd("effect clear @p");
	}

	/** A dark cave: floor at y=57, ceiling at y=61. */
	private void cave() {
		cmd("time set midnight");
		cmd("fill -9 57 -9 9 60 9 air");
		cmd("fill -14 61 -14 14 63 14 stone");
	}

	private void kit(String... items) {
		for (String item : items) {
			cmd("give @p " + item);
		}
		tick(2);
	}

	private void armor() {
		cmd("item replace entity @p armor.head with iron_helmet");
		cmd("item replace entity @p armor.chest with iron_chestplate");
		cmd("item replace entity @p armor.legs with iron_leggings");
		cmd("item replace entity @p armor.feet with iron_boots");
	}

	private void tp(int x, int y, int z) {
		cmd("tp @p " + x + ".5 " + y + " " + z + ".5");
		cmd("gamemode survival @p");
		tick(10);
	}

	private void select(int x1, int y1, int z1, int x2, int y2, int z2) {
		context.runOnClient(mc -> {
			selection().corner1 = new BlockPos(x1, y1, z1);
			selection().corner2 = new BlockPos(x2, y2, z2);
		});
	}

	private void start() {
		lowestHealth = 20;
		context.runOnClient(mc -> AreaMinerClient.MINER.start(mc));
	}

	private void finish(int timeout) {
		String last = "";
		for (int i = 0; i < timeout; i++) {
			tick(1);
			String action = AreaMinerClient.MINER.action();
			if (!action.equals(last) && Boolean.getBoolean("areaminer.trace")) {
				log(i + " " + status());
			}
			last = action;
			if (state() != Miner.State.RUNNING && state() != Miner.State.STOPPING) {
				log("  finished after " + i + " ticks: " + message());
				check(context.computeOnClient(mc -> mc.player.isAlive()), "player survived");
				return;
			}
		}
		throw new AssertionError("timed out after " + timeout + " ticks, left: " + leftovers());
	}

	private void tick(int n) {
		for (int i = 0; i < n; i++) {
			context.waitTick();
			// The client thread is parked between ticks, so reading it directly is safe and much faster.
			lowestHealth = Math.min(lowestHealth, client.player.getHealth());
			try {
				Thread.sleep(PACE);
			} catch (InterruptedException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	private TestServerContext server() {
		return dedicatedServer != null ? dedicatedServer : world.getServer();
	}

	private void cmd(String command) {
		server().runCommand(command);
	}

	private static Selection selection() {
		return AreaMinerClient.MINER.selection;
	}

	private static Miner.State state() {
		return AreaMinerClient.MINER.state();
	}

	private static String message() {
		return AreaMinerClient.MINER.lastMessage();
	}

	private String status() {
		return context.computeOnClient(mc -> String.format("%s | %s | at %s | hp %.1f food %d | mined %d | %s", state(),
				AreaMinerClient.MINER.action(), mc.player.blockPosition().toShortString(), mc.player.getHealth(),
				mc.player.getFoodData().getFoodLevel(), AreaMinerClient.MINER.mined(), message()));
	}

	private String leftovers() {
		return server().computeOnServer(server -> {
			StringBuilder text = new StringBuilder();
			int n = 0;
			for (BlockPos p : BlockPos.betweenClosed(selection().min(), selection().max())) {
				BlockState s = server.overworld().getBlockState(p);
				if (!s.isAir() && n++ < 6) {
					text.append(p.toShortString()).append('=').append(s.getBlock().getDescriptionId()).append("; ");
				}
			}
			return n + " blocks " + text;
		});
	}

	private void assertCleared() {
		tick(5);
		String left = leftovers();
		check(left.startsWith("0 "), "area is clear on the server, left: " + left);
	}

	private void assertUnhurt() {
		check(lowestHealth >= 20, "took no damage, lowest health " + lowestHealth);
	}

	private void assertMessage(String part) {
		check(message().contains(part), "message contains '" + part + "': " + message());
	}

	private int count(String item) {
		return server().computeOnServer(server -> {
			ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
			int n = 0;
			for (int i = 0; i < 41; i++) {
				ItemStack stack = player.getInventory().getItem(i);
				if (stack.getItemHolder().getRegisteredName().equals("minecraft:" + item)) {
					n += stack.getCount();
				}
			}
			return n;
		});
	}

	private int entities(String type) {
		return server().computeOnServer(server -> {
			int n = 0;
			for (Entity e : server.overworld().getAllEntities()) {
				if (e.isAlive() && e.getType().toShortString().equals(type)) {
					n++;
				}
			}
			return n;
		});
	}

	private float minHealthOf(Predicate<Entity> filter) {
		return server().computeOnServer(server -> {
			float min = Float.MAX_VALUE;
			for (Entity e : server.overworld().getAllEntities()) {
				if (e instanceof LivingEntity living && filter.test(e)) {
					min = Math.min(min, living.getHealth());
				}
			}
			return min;
		});
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError("expected: " + what);
		}
	}

	private static void log(String text) {
		System.out.println("[AM-TEST] " + text);
	}
}
