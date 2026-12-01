package com.example.helperbot;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.List;
import java.util.function.Consumer;

public class BotMod implements ModInitializer {
    public static final EntityType<BotEntity> BOT = EntityType.Builder
            .<BotEntity>create(BotEntity::new, SpawnGroup.MISC)
            .dimensions(0.6f, 1.95f)
            .eyeHeight(1.62f)
            .maxTrackingRange(10)
            .build("bot");

    public static final Item CORE = new BotCoreItem(new Item.Settings().maxCount(1));

    @Override
    public void onInitialize() {
        Registry.register(Registries.ENTITY_TYPE, id("bot"), BOT);
        Registry.register(Registries.ITEM, id("bot_core"), CORE);
        FabricDefaultAttributeRegistry.register(BOT, BotEntity.createBotAttributes());
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(entries -> entries.add(CORE));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            LiteralArgumentBuilder<ServerCommandSource> root = CommandManager.literal("bot");
            for (BotMode mode : BotMode.values()) {
                root.then(CommandManager.literal(mode.command).executes(context ->
                        forEachBot(context.getSource(), mode.title, bot -> bot.setMode(mode))));
            }
            root.then(CommandManager.literal("come").executes(context -> {
                ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
                return forEachBot(context.getSource(), "Иду к вам", bot -> {
                    bot.requestTeleport(player.getX(), player.getY(), player.getZ());
                    bot.setMode(BotMode.FOLLOW);
                });
            }));
            root.then(CommandManager.literal("remove").executes(context ->
                    forEachBot(context.getSource(), "Бот разобран", BotEntity::dismantle)));
            root.then(CommandManager.literal("robot").executes(context ->
                    forEachBot(context.getSource(), "Обычный скин", bot -> bot.setAqua(false))));
            dispatcher.register(root);

            // /aqua меняет скин ваших ботов поблизости.
            dispatcher.register(CommandManager.literal("aqua").executes(context ->
                    forEachBot(context.getSource(), "Скин «Аква»", bot -> bot.setAqua(true))));
        });
    }

    /** Выполняет действие со всеми ботами игрока поблизости. */
    private static int forEachBot(ServerCommandSource source, String message, Consumer<BotEntity> action)
            throws CommandSyntaxException {
        ServerPlayerEntity player = source.getPlayerOrThrow();
        List<BotEntity> bots = player.getServerWorld().getEntitiesByClass(BotEntity.class,
                player.getBoundingBox().expand(128), bot -> bot.isOwner(player));
        if (bots.isEmpty()) {
            source.sendFeedback(() -> Text.literal("Рядом нет вашего бота"), false);
            return 0;
        }
        bots.forEach(action);
        source.sendFeedback(() -> Text.literal("Бот: " + message), false);
        return bots.size();
    }

    public static Identifier id(String path) {
        return Identifier.of("helperbot", path);
    }
}
