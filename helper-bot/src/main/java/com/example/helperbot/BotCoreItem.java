package com.example.helperbot;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** ПКМ по блоку: появляется ваш бот. */
public class BotCoreItem extends Item {
    public BotCoreItem(Settings settings) {
        super(settings);
    }

    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        World world = context.getWorld();
        PlayerEntity player = context.getPlayer();
        BlockPos pos = context.getBlockPos().offset(context.getSide());
        if (player == null || !world.getBlockState(pos).getCollisionShape(world, pos).isEmpty()) {
            return ActionResult.FAIL;
        }
        if (!world.isClient) {
            BotEntity bot = new BotEntity(BotMod.BOT, world);
            bot.refreshPositionAndAngles(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5,
                    context.getPlayerYaw() + 180, 0);
            bot.setOwner(player);
            world.spawnEntity(bot);
            context.getStack().decrementUnlessCreative(1, player);
        }
        return ActionResult.success(world.isClient);
    }
}
