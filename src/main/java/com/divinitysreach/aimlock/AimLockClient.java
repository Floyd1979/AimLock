package com.divinitysreach.aimlock;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

public class AimLockClient implements ClientModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("AimLock");
    private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("aimlock.properties");

    /** Read by the mixin every frame. */
    public static volatile boolean locked = false;

    /** True: hold the direction you were facing when the lock started. False: keep pointing at the saved spot. */
    private static boolean directionMode = false;
    private static float lockYaw, lockPitch;

    /*
     * Default: the exact point the crosshair hit in the screenshot. Standing at 68816.300 73 -69462.700,
     * facing -74.2 / -78.2, the look ray hits the underside of the iron trapdoor at 68816 75 -69463 here.
     * Nudged 0.01 into the trapdoor so the crosshair always lands on it.
     */
    private static Vec3 target = new Vec3(68816.378, 75.010, -69462.677);

    /** Holds right-click every tick, even while the game window is not focused. */
    private static boolean autoClick = false;
    /** The player's own "Pause on Lost Focus" setting, put back when auto right-click turns off. */
    private static Boolean savedPauseOnLostFocus = null;

    /** What the selected hotbar slot holds, remembered so it can be refilled even after it runs out. */
    private static ItemStack refillItem = ItemStack.EMPTY;
    private static int refillCooldown = 0;

    /** Inventory as it was when auto right-click turned on (menu slots 9-44), so items you already had are never thrown. */
    private static final ItemStack[] startInv = new ItemStack[InventoryMenu.USE_ROW_SLOT_END];
    private static int throwCooldown = 0;

    private static KeyMapping toggleKey;
    private static KeyMapping saveKey;
    private static KeyMapping clickKey;
    private static KeyMapping directionKey;

    @Override
    public void onInitializeClient() {
        load();

        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.aimlock.toggle", InputConstants.KEY_J, KeyMapping.Category.MISC));
        saveKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.aimlock.save", InputConstants.KEY_H, KeyMapping.Category.MISC));
        clickKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.aimlock.click", InputConstants.KEY_K, KeyMapping.Category.MISC));
        directionKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.aimlock.direction", InputConstants.KEY_G, KeyMapping.Category.MISC));

        // Runs before vanilla reads the keys this tick, so the held right-click is seen even when unfocused.
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            if (!autoClick) return;
            if (client.player == null) { setAutoClick(false); return; }
            client.options.pauseOnLostFocus = false;
            client.options.keyUse.setDown(true);
            refillHotbar(client);
            throwPickups(client);
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.consumeClick()) setLocked(!locked);
            while (directionKey.consumeClick()) toggleDirectionLock();
            while (saveKey.consumeClick()) saveCrosshairPoint();
            while (clickKey.consumeClick()) setAutoClick(!autoClick);
            if (locked) apply(client.player);
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(ClientCommands.literal("aimlock")
                .executes(ctx -> { setLocked(!locked); return 1; })
                .then(ClientCommands.literal("on").executes(ctx -> { setLocked(true); return 1; }))
                .then(ClientCommands.literal("off").executes(ctx -> { setLocked(false); return 1; }))
                .then(ClientCommands.literal("toggle").executes(ctx -> { setLocked(!locked); return 1; }))
                .then(ClientCommands.literal("direction").executes(ctx -> { toggleDirectionLock(); return 1; }))
                .then(ClientCommands.literal("click")
                    .executes(ctx -> { setAutoClick(!autoClick); return 1; })
                    .then(ClientCommands.literal("on").executes(ctx -> { setAutoClick(true); return 1; }))
                    .then(ClientCommands.literal("off").executes(ctx -> { setAutoClick(false); return 1; })))
                .then(ClientCommands.literal("set")
                    .executes(ctx -> { saveCrosshairPoint(); return 1; })
                    .then(ClientCommands.argument("x", DoubleArgumentType.doubleArg())
                        .then(ClientCommands.argument("y", DoubleArgumentType.doubleArg())
                            .then(ClientCommands.argument("z", DoubleArgumentType.doubleArg())
                                .executes(ctx -> {
                                    setTarget(new Vec3(
                                        DoubleArgumentType.getDouble(ctx, "x"),
                                        DoubleArgumentType.getDouble(ctx, "y"),
                                        DoubleArgumentType.getDouble(ctx, "z")));
                                    return 1;
                                })))))));

        LOGGER.info("AimLock loaded, target point {}", fmt(target));
    }

    /** Points the crosshair straight at the saved point from wherever the player's eyes are. */
    private static void apply(LocalPlayer p) {
        if (p == null) return;
        if (directionMode) { setRotation(p, lockYaw, lockPitch); return; }
        Vec3 d = target.subtract(p.getEyePosition());
        double horiz = Math.sqrt(d.x * d.x + d.z * d.z);
        float yaw = Mth.wrapDegrees((float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90.0));
        float pitch = Mth.clamp((float) -Math.toDegrees(Math.atan2(d.y, horiz)), -90f, 90f);
        setRotation(p, yaw, pitch);
    }

    private static void setRotation(LocalPlayer p, float yaw, float pitch) {
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.yRotO = yaw;
        p.xRotO = pitch;
        p.setYHeadRot(yaw);
    }

    /** Spot lock (J): keeps pointing at the saved spot, even as you move. */
    public static void setLocked(boolean on) {
        directionMode = false;
        locked = on;
        if (on) apply(Minecraft.getInstance().player);
        msg(Component.literal("Aim lock: ").append(on
            ? Component.literal("ON").withStyle(ChatFormatting.GREEN)
            : Component.literal("OFF").withStyle(ChatFormatting.RED)));
    }

    /** Direction lock (G): freezes the way you are facing right now, so moving shifts the crosshair with you. */
    public static void toggleDirectionLock() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (locked) { setLocked(false); return; }
        if (p == null) return;
        lockYaw = p.getYRot();
        lockPitch = p.getXRot();
        directionMode = true;
        locked = true;
        msg(Component.literal("Direction lock: ").append(Component.literal("ON").withStyle(ChatFormatting.GREEN))
            .append(Component.literal(String.format(Locale.ROOT, " (%.1f / %.1f)", lockYaw, lockPitch))));
    }

    /**
     * Tops the selected hotbar slot back up to a full stack from the rest of the inventory.
     * Picks up a matching stack, drops it on the hotbar slot (it merges up to the max), and puts any leftover back.
     */
    private static void refillHotbar(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) return;
        if (refillCooldown > 0) { refillCooldown--; return; }

        int sel = p.getInventory().getSelectedSlot();
        ItemStack held = p.getInventory().getItem(sel);
        if (!held.isEmpty()) refillItem = held.copyWithCount(1);
        if (refillItem.isEmpty()) return;
        if (!held.isEmpty() && held.getCount() >= held.getMaxStackSize()) return;

        // Only touch the inventory when no screen is open and nothing is on the cursor.
        InventoryMenu menu = p.inventoryMenu;
        if (mc.gui.screen() != null || p.containerMenu != menu || !menu.getCarried().isEmpty()) return;

        int target = InventoryMenu.USE_ROW_SLOT_START + sel; // hotbar slot in the inventory menu
        int source = -1;
        // Main inventory first (9-35), then the other hotbar slots (36-44).
        for (int i = InventoryMenu.INV_SLOT_START; i < InventoryMenu.USE_ROW_SLOT_END; i++) {
            if (i == target) continue;
            ItemStack s = menu.slots.get(i).getItem();
            if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, refillItem)) { source = i; break; }
        }
        if (source < 0) return; // nothing left to refill with

        int id = menu.containerId;
        mc.gameMode.handleContainerInput(id, source, 0, ContainerInput.PICKUP, p);
        mc.gameMode.handleContainerInput(id, target, 0, ContainerInput.PICKUP, p);
        if (!menu.getCarried().isEmpty()) {
            mc.gameMode.handleContainerInput(id, source, 0, ContainerInput.PICKUP, p);
        }
        refillCooldown = 4;
    }

    /**
     * Throws out anything picked up since auto right-click started that doesn't match the selected hotbar item.
     * Stacks you already had stay; if one of them grows, only the extra is thrown.
     */
    private static void throwPickups(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null || refillItem.isEmpty()) return;
        if (throwCooldown > 0) { throwCooldown--; return; }
        InventoryMenu menu = p.inventoryMenu;
        if (mc.gui.screen() != null || p.containerMenu != menu || !menu.getCarried().isEmpty()) return;

        for (int i = InventoryMenu.INV_SLOT_START; i < InventoryMenu.USE_ROW_SLOT_END; i++) {
            ItemStack now = menu.slots.get(i).getItem();
            if (now.isEmpty() || ItemStack.isSameItemSameComponents(now, refillItem)) continue;
            ItemStack before = startInv[i] == null ? ItemStack.EMPTY : startInv[i];
            if (ItemStack.isSameItemSameComponents(now, before)) {
                if (now.getCount() <= before.getCount()) continue;
                mc.gameMode.handleContainerInput(menu.containerId, i, 0, ContainerInput.THROW, p); // one item
            } else {
                mc.gameMode.handleContainerInput(menu.containerId, i, 1, ContainerInput.THROW, p); // whole stack
            }
            throwCooldown = 2;
            return;
        }
    }

    private static void snapshotInventory(LocalPlayer p) {
        for (int i = 0; i < startInv.length; i++) startInv[i] = null;
        if (p == null) return;
        for (int i = InventoryMenu.INV_SLOT_START; i < InventoryMenu.USE_ROW_SLOT_END; i++) {
            startInv[i] = p.inventoryMenu.slots.get(i).getItem().copy();
        }
    }

    public static void setAutoClick(boolean on) {
        Minecraft mc = Minecraft.getInstance();
        if (on == autoClick) return;
        autoClick = on;
        refillItem = ItemStack.EMPTY;
        refillCooldown = 0;
        throwCooldown = 0;
        snapshotInventory(on ? mc.player : null);
        if (on) {
            savedPauseOnLostFocus = mc.options.pauseOnLostFocus;
            mc.options.pauseOnLostFocus = false;
        } else {
            mc.options.keyUse.setDown(false);
            if (savedPauseOnLostFocus != null) mc.options.pauseOnLostFocus = savedPauseOnLostFocus;
            savedPauseOnLostFocus = null;
        }
        msg(Component.literal("Auto right-click: ").append(on
            ? Component.literal("ON").withStyle(ChatFormatting.GREEN)
            : Component.literal("OFF").withStyle(ChatFormatting.RED)));
    }

    /** Saves the exact point on the block the crosshair is touching right now. */
    private static void saveCrosshairPoint() {
        Minecraft mc = Minecraft.getInstance();
        HitResult hit = mc.hitResult;
        if (mc.player != null && hit instanceof BlockHitResult && hit.getType() == HitResult.Type.BLOCK) {
            // Step 0.01 past the surface so the point sits just inside the block, not on its edge.
            setTarget(hit.getLocation().add(mc.player.getLookAngle().scale(0.01)));
        } else {
            msg(Component.literal("Aim lock: not looking at a block").withStyle(ChatFormatting.RED));
        }
    }

    private static void setTarget(Vec3 point) {
        target = point;
        save();
        if (locked && !directionMode) apply(Minecraft.getInstance().player);
        msg(Component.literal("Aim spot saved: " + fmt(target)).withStyle(ChatFormatting.AQUA));
    }

    private static String fmt(Vec3 v) {
        return String.format(Locale.ROOT, "%.3f %.3f %.3f", v.x, v.y, v.z);
    }

    private static void msg(Component c) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) p.sendOverlayMessage(c);
    }

    private static void load() {
        if (!Files.exists(CONFIG)) return;
        try (var r = Files.newBufferedReader(CONFIG, StandardCharsets.UTF_8)) {
            Properties props = new Properties();
            props.load(r);
            if (props.containsKey("px") && props.containsKey("py") && props.containsKey("pz")) {
                target = new Vec3(
                    Double.parseDouble(props.getProperty("px").trim()),
                    Double.parseDouble(props.getProperty("py").trim()),
                    Double.parseDouble(props.getProperty("pz").trim()));
            }
        } catch (IOException | NumberFormatException e) {
            LOGGER.warn("Could not read config", e);
        }
    }

    private static void save() {
        try {
            Files.createDirectories(CONFIG.getParent());
            String nl = System.lineSeparator();
            Files.writeString(CONFIG, "px=" + target.x + nl + "py=" + target.y + nl + "pz=" + target.z + nl,
                StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Could not save config", e);
        }
    }
}
