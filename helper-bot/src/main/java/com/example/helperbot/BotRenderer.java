package com.example.helperbot;

import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.Identifier;

/** Модель игрока: показывает все слои скина. */
public class BotRenderer extends BipedEntityRenderer<BotEntity, PlayerEntityModel<BotEntity>> {
    private static final Identifier ROBOT = BotMod.id("textures/entity/bot.png");
    private static final Identifier AQUA = BotMod.id("textures/entity/aqua.png");

    public BotRenderer(EntityRendererFactory.Context context) {
        super(context, new PlayerEntityModel<>(context.getPart(EntityModelLayers.PLAYER), false), 0.5f);
    }

    @Override
    public Identifier getTexture(BotEntity bot) {
        return bot.isAqua() ? AQUA : ROBOT;
    }
}
