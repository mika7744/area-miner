package neko.areaminer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Set;

/** Everything that picks or moves items. Slots are main-inventory indices 0-35 (0-8 is the hotbar). */
public final class Inv {
	/** Tools and weapons are never used below this many remaining uses. */
	static final int MIN_DURABILITY = 8;
	static final int NONE = -1;

	private static final Set<Item> BAD_FOOD = Set.of(
			Items.ROTTEN_FLESH, Items.SPIDER_EYE, Items.POISONOUS_POTATO, Items.PUFFERFISH,
			Items.CHICKEN, Items.SUSPICIOUS_STEW, Items.CHORUS_FRUIT);
	private static final Set<Item> EMERGENCY_FOOD = Set.of(Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE);

	private Inv() {
	}

	static boolean isWornOut(ItemStack stack) {
		return stack.isDamageableItem() && stack.getMaxDamage() - stack.getDamageValue() <= MIN_DURABILITY;
	}

	/** True if mining this block has to wait because the tool in hand would soon break. */
	public static boolean mustSpareTool(LocalPlayer player, BlockState state) {
		ItemStack tool = player.getMainHandItem();
		return Config.get().protectTools && !player.getAbilities().instabuild && tool.has(DataComponents.TOOL)
				&& isWornOut(tool) && state.getDestroySpeed(player.level(), player.blockPosition()) != 0;
	}

	/** Slot of the fastest usable tool that makes the block drop its items, or NONE if there is none. */
	static int bestTool(LocalPlayer player, BlockState state) {
		int best = NONE;
		float bestScore = -1;
		for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (isWornOut(stack) || state.requiresCorrectToolForDrops() && !stack.isCorrectToolForDrops(state)) {
				continue;
			}
			float speed = stack.getDestroySpeed(state);
			if (speed > 1) {
				int efficiency = level(player, stack, Enchantments.EFFICIENCY);
				speed += efficiency > 0 ? efficiency * efficiency + 1 : 0;
			}
			// Equal speed: spare anything that has durability, then prefer what is already at hand.
			float score = speed * 10 + (stack.isDamageableItem() ? 0 : 2) + (i < 9 ? 1 : 0);
			if (score > bestScore) {
				bestScore = score;
				best = i;
			}
		}
		return best;
	}

	/** True if any usable tool of the kind this block needs exists, even if its tier is too low. */
	static boolean hasToolKindFor(LocalPlayer player, BlockState state) {
		for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (!isWornOut(stack) && stack.has(DataComponents.TOOL) && stack.getDestroySpeed(state) > 1) {
				return true;
			}
		}
		return false;
	}

	/** Slot of the weapon with the best damage per second, or NONE for bare hands. */
	static int bestWeapon(LocalPlayer player, boolean allowSweep) {
		int best = NONE;
		double bestScore = 4; // bare hand: 1 damage, 4 attacks per second
		for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (stack.isEmpty() || isWornOut(stack) || stack.has(DataComponents.PIERCING_WEAPON)
					|| !allowSweep && stack.is(ItemTags.SWORDS)) {
				continue;
			}
			double[] stats = {1, 4};
			stack.forEachModifier(EquipmentSlotGroup.MAINHAND, (attribute, modifier, display) -> {
				if (attribute.is(Attributes.ATTACK_DAMAGE)) {
					stats[0] += modifier.amount();
				} else if (attribute.is(Attributes.ATTACK_SPEED)) {
					stats[1] += modifier.amount();
				}
			});
			int sharpness = level(player, stack, Enchantments.SHARPNESS);
			double score = (stats[0] + (sharpness > 0 ? 0.5 * sharpness + 0.5 : 0)) * stats[1];
			if (score > bestScore) {
				bestScore = score;
				best = i;
			}
		}
		return best;
	}

	static int bestFood(LocalPlayer player, boolean emergency) {
		int best = NONE;
		float bestScore = -1;
		for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
			ItemStack stack = player.getInventory().getItem(i);
			FoodProperties food = stack.get(DataComponents.FOOD);
			if (food == null || BAD_FOOD.contains(stack.getItem()) || !player.canEat(food.canAlwaysEat())) {
				continue;
			}
			boolean special = EMERGENCY_FOOD.contains(stack.getItem());
			if (special && !emergency) {
				continue;
			}
			float score = food.nutrition() + food.saturation() + (special ? 100 : 0);
			if (score > bestScore) {
				bestScore = score;
				best = i;
			}
		}
		return best;
	}

	/** Slot of a block from the scaffold list, the only blocks that are ever placed. */
	static int throwaway(LocalPlayer player) {
		List<Item> allowed = Config.get().scaffoldItems();
		for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
			if (allowed.contains(player.getInventory().getItem(i).getItem())) {
				return i;
			}
		}
		return NONE;
	}

	static int countThrowaway(LocalPlayer player) {
		List<Item> allowed = Config.get().scaffoldItems();
		int count = 0;
		for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
			ItemStack stack = player.getInventory().getItem(i);
			count += allowed.contains(stack.getItem()) ? stack.getCount() : 0;
		}
		return count;
	}

	static int find(LocalPlayer player, Item item) {
		for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
			if (player.getInventory().getItem(i).is(item)) {
				return i;
			}
		}
		return NONE;
	}

	static boolean isFull(LocalPlayer player) {
		return player.getInventory().getFreeSlot() == NONE;
	}

	/** Puts the stack in the main hand, swapping it into the hotbar if needed. False: not possible right now. */
	static boolean hold(Minecraft mc, int slot) {
		LocalPlayer player = mc.player;
		Inventory inventory = player.getInventory();
		if (Inventory.isHotbarSlot(slot)) {
			inventory.setSelectedSlot(slot);
			return true;
		}
		if (player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) {
			return false;
		}
		int target = inventory.getSelectedSlot();
		for (int i = 0; i < 9; i++) {
			ItemStack stack = inventory.getItem(i);
			if (stack.isEmpty()) {
				target = i;
				break;
			}
			if (!stack.isDamageableItem() && !stack.has(DataComponents.FOOD)) {
				target = i;
			}
		}
		mc.gameMode.handleInventoryMouseClick(player.inventoryMenu.containerId, slot, target, ClickType.SWAP, player);
		inventory.setSelectedSlot(target);
		return true;
	}

	/** Selects a hotbar slot without durability, so nothing gets worn by accident. */
	static void holdNothing(LocalPlayer player) {
		for (int i = 0; i < 9; i++) {
			if (!player.getInventory().getItem(i).isDamageableItem()) {
				player.getInventory().setSelectedSlot(i);
				return;
			}
		}
	}

	static int level(LocalPlayer player, ItemStack stack, ResourceKey<Enchantment> key) {
		return player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
				.map(holder -> stack.getEnchantments().getLevel(holder)).orElse(0);
	}
}
