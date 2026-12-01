package com.example.helperbot;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.CropBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Работа бота: поиск блока, путь к нему, добыча. */
class BotWork {
    private static final int SEARCH = 12;       // радиус поиска
    private static final int AREA = 24;         // дальше от места старта не уходит
    private static final double REACH = 4.5;    // дальность руки
    private static final int BREAK_TICKS = 30;  // время добычи блока
    private static final int GIVE_UP = 200;     // не дошёл за 10 секунд: ищем другой
    private static final int MAX_LOGS = 64;     // блоков дерева за раз

    private final BotEntity bot;
    private final Set<BlockPos> ignored = new HashSet<>();
    private BlockPos anchor = BlockPos.ORIGIN;
    private BlockPos target;
    private int walking;
    private int progress;
    private int wait;

    BotWork(BotEntity bot) {
        this.bot = bot;
    }

    void reset(BlockPos start) {
        interrupted();
        anchor = start.toImmutable();
        ignored.clear();
        wait = 0;
    }

    void interrupted() {
        if (target != null && progress > 0) {
            bot.getWorld().setBlockBreakingInfo(bot.getId(), target, -1);
        }
        target = null;
        walking = 0;
        progress = 0;
    }

    double distanceFromAnchor() {
        return Math.sqrt(bot.getBlockPos().getSquaredDistance(anchor));
    }

    void returnToAnchor() {
        bot.getNavigation().startMovingTo(anchor.getX() + 0.5, anchor.getY(), anchor.getZ() + 0.5, 1.0);
    }

    void write(NbtCompound nbt) {
        nbt.putLong("BotAnchor", anchor.asLong());
    }

    void read(NbtCompound nbt) {
        if (nbt.contains("BotAnchor")) {
            anchor = BlockPos.fromLong(nbt.getLong("BotAnchor"));
        }
    }

    void tick() {
        if (!(bot.getWorld() instanceof ServerWorld world)) {
            return;
        }
        if (bot.age % 20 == 0) {
            equipTool(); // после боя возвращаем рабочий инструмент
        }
        if (wait > 0) {
            wait--;
            return;
        }
        if (target == null) {
            target = find(world);
            if (target == null) {
                if (distanceFromAnchor() > 3) {
                    returnToAnchor();
                }
                bot.tellOwner("не нахожу, что делать");
                wait = 100;
                return;
            }
        }
        if (!isWanted(world, target)) {
            interrupted();
            return;
        }

        Vec3d center = Vec3d.ofCenter(target);
        double reach = bot.getMode() == BotMode.FISH ? 4.0 : REACH;
        if (bot.getEyePos().squaredDistanceTo(center) > reach * reach) {
            if (walking % 20 == 0) {
                bot.getNavigation().startMovingTo(center.x, target.getY(), center.z, 1.0);
            }
            if (++walking > GIVE_UP) {
                if (ignored.size() > 300) {
                    ignored.clear();
                }
                ignored.add(target);
                interrupted();
            }
            return;
        }

        bot.getNavigation().stop();
        walking = 0;
        bot.getLookControl().lookAt(center.x, center.y, center.z);
        if (bot.getMode() == BotMode.FISH) {
            fish(world, center);
            return;
        }

        progress++;
        if (progress % 6 == 0) {
            bot.swingHand(Hand.MAIN_HAND);
        }
        world.setBlockBreakingInfo(bot.getId(), target, progress * 9 / BREAK_TICKS);
        if (progress >= BREAK_TICKS) {
            world.setBlockBreakingInfo(bot.getId(), target, -1);
            switch (bot.getMode()) {
                case WOOD -> fellTree(world, target);
                case FARM -> harvestCrop(world, target);
                default -> mine(world, target);
            }
            target = null;
            progress = 0;
            wait = 5;
            checkFull();
        }
    }

    private void equipTool() {
        Item tool = switch (bot.getMode()) {
            case WOOD -> Items.IRON_AXE;
            case MINE -> Items.IRON_PICKAXE;
            case FARM -> Items.IRON_HOE;
            default -> Items.FISHING_ROD;
        };
        if (!bot.getMainHandStack().isOf(tool)) {
            bot.equipStack(EquipmentSlot.MAINHAND, new ItemStack(tool));
        }
    }

    private BlockPos find(ServerWorld world) {
        BlockPos here = bot.getBlockPos();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.iterate(here.add(-SEARCH, -4, -SEARCH), here.add(SEARCH, 6, SEARCH))) {
            double distance = pos.getSquaredDistance(here);
            if (distance < bestDistance && pos.getSquaredDistance(anchor) <= AREA * AREA
                    && !ignored.contains(pos) && isWanted(world, pos)) {
                best = pos.toImmutable();
                bestDistance = distance;
            }
        }
        return best;
    }

    private boolean isWanted(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return switch (bot.getMode()) {
            case WOOD -> state.isIn(BlockTags.LOGS) && isNaturalTree(world, pos);
            case MINE -> isOre(state) && isExposed(world, pos);
            case FARM -> state.getBlock() instanceof CropBlock crop && crop.isMature(state);
            case FISH -> state.getFluidState().isIn(FluidTags.WATER) && world.isAir(pos.up());
            default -> false;
        };
    }

    private static boolean isOre(BlockState state) {
        return state.isIn(BlockTags.COAL_ORES) || state.isIn(BlockTags.IRON_ORES)
                || state.isIn(BlockTags.COPPER_ORES) || state.isIn(BlockTags.GOLD_ORES)
                || state.isIn(BlockTags.REDSTONE_ORES) || state.isIn(BlockTags.LAPIS_ORES)
                || state.isIn(BlockTags.DIAMOND_ORES) || state.isIn(BlockTags.EMERALD_ORES);
    }

    /** Копаем только ту руду, у которой есть открытая сторона. */
    private static boolean isExposed(ServerWorld world, BlockPos pos) {
        for (Direction side : Direction.values()) {
            if (world.isAir(pos.offset(side))) {
                return true;
            }
        }
        return false;
    }

    /** Защита построек: рядом сверху должна быть листва, выросшая сама. */
    private static boolean isNaturalTree(ServerWorld world, BlockPos log) {
        for (BlockPos pos : BlockPos.iterate(log.add(-2, 1, -2), log.add(2, 9, 2))) {
            BlockState state = world.getBlockState(pos);
            if (state.contains(LeavesBlock.PERSISTENT) && !state.get(LeavesBlock.PERSISTENT)) {
                return true;
            }
        }
        return false;
    }

    private void fellTree(ServerWorld world, BlockPos start) {
        Block type = world.getBlockState(start).getBlock();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        queue.add(start);
        seen.add(start);
        int broken = 0;
        while (!queue.isEmpty() && broken < MAX_LOGS) {
            BlockPos pos = queue.poll();
            if (!world.getBlockState(pos).isOf(type)) {
                continue;
            }
            mine(world, pos);
            broken++;
            for (BlockPos near : BlockPos.iterate(pos.add(-1, 0, -1), pos.add(1, 1, 1))) {
                BlockPos next = near.toImmutable();
                if (seen.add(next)) {
                    queue.add(next);
                }
            }
        }
    }

    private void mine(ServerWorld world, BlockPos pos) {
        List<ItemStack> drops = drops(world, pos);
        world.breakBlock(pos, false);
        drops.forEach(this::store);
    }

    private void harvestCrop(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (!(state.getBlock() instanceof CropBlock crop)) {
            return;
        }
        List<ItemStack> drops = drops(world, pos);
        Item seed = crop.asItem();
        boolean replant = false;
        for (ItemStack stack : drops) {
            if (stack.isOf(seed) && !stack.isEmpty()) {
                stack.decrement(1); // одно семя уходит на новую посадку
                replant = true;
                break;
            }
        }
        world.breakBlock(pos, false);
        if (replant) {
            world.setBlockState(pos, crop.withAge(0));
        }
        drops.forEach(this::store);
    }

    private List<ItemStack> drops(ServerWorld world, BlockPos pos) {
        return Block.getDroppedStacks(world.getBlockState(pos), world, pos,
                world.getBlockEntity(pos), bot, bot.getMainHandStack());
    }

    private void fish(ServerWorld world, Vec3d water) {
        if (progress == 0) {
            bot.swingHand(Hand.MAIN_HAND);
            progress = 1;
            wait = 160 + bot.getRandom().nextInt(200); // клюёт через 8–18 секунд
            return;
        }
        int roll = bot.getRandom().nextInt(100);
        Item catched = roll < 60 ? Items.COD : roll < 85 ? Items.SALMON
                : roll < 95 ? Items.PUFFERFISH : Items.TROPICAL_FISH;
        world.spawnParticles(ParticleTypes.SPLASH, water.x, water.y + 0.5, water.z, 25, 0.2, 0.1, 0.2, 0.1);
        world.playSound(null, target, SoundEvents.ENTITY_FISHING_BOBBER_SPLASH, SoundCategory.NEUTRAL, 0.7f, 1f);
        bot.swingHand(Hand.MAIN_HAND);
        store(new ItemStack(catched));
        progress = 0;
        wait = 20;
        checkFull();
    }

    private void store(ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        ItemStack rest = bot.inventory.addStack(stack);
        if (!rest.isEmpty()) {
            bot.dropStack(rest);
        }
    }

    private void checkFull() {
        for (int i = 0; i < bot.inventory.size(); i++) {
            if (bot.inventory.getStack(i).isEmpty()) {
                return;
            }
        }
        bot.setMode(BotMode.FOLLOW);
        bot.tellOwner("инвентарь полон, иду к вам");
    }
}
