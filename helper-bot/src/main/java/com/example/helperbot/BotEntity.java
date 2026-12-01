package com.example.helperbot;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
import net.minecraft.entity.ai.goal.SwimGoal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.Angerable;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventories;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.ItemScatterer;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.world.World;

import java.util.Comparator;
import java.util.UUID;

public class BotEntity extends PathAwareEntity {
    private static final int SLOTS = 27;
    private static final double FIGHT_RANGE = 12;

    private static final TrackedData<Boolean> AQUA =
            DataTracker.registerData(BotEntity.class, TrackedDataHandlerRegistry.BOOLEAN);

    final SimpleInventory inventory = new SimpleInventory(SLOTS) {
        @Override
        public boolean canPlayerUse(PlayerEntity player) {
            return BotEntity.this.isAlive() && player.squaredDistanceTo(BotEntity.this) < 64;
        }
    };

    private final BotWork work = new BotWork(this);
    private UUID owner;
    private BotMode mode = BotMode.FOLLOW;
    private int attackCooldown;

    public BotEntity(EntityType<? extends BotEntity> type, World world) {
        super(type, world);
        setPersistent();
        setEquipmentDropChance(EquipmentSlot.MAINHAND, 0); // инструменты бота не выпадают
        updateName();
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(AQUA, false);
    }

    /** Какой скин носит бот. */
    public boolean isAqua() {
        return dataTracker.get(AQUA);
    }

    public void setAqua(boolean aqua) {
        dataTracker.set(AQUA, aqua);
        updateName();
    }

    public static DefaultAttributeContainer.Builder createBotAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 40)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.32)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 3)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 32);
    }

    @Override
    protected void initGoals() {
        goalSelector.add(0, new SwimGoal(this));
        goalSelector.add(8, new LookAtEntityGoal(this, PlayerEntity.class, 8));
    }

    public void setOwner(PlayerEntity player) {
        owner = player.getUuid();
        setMode(BotMode.FOLLOW);
    }

    public boolean isOwner(PlayerEntity player) {
        return player.getUuid().equals(owner);
    }

    public PlayerEntity getOwnerPlayer() {
        return owner == null ? null : getWorld().getPlayerByUuid(owner);
    }

    public BotMode getMode() {
        return mode;
    }

    public void setMode(BotMode newMode) {
        mode = newMode;
        getNavigation().stop();
        work.reset(getBlockPos());
        Item tool = switch (newMode) {
            case WOOD -> Items.IRON_AXE;
            case MINE -> Items.IRON_PICKAXE;
            case FARM -> Items.IRON_HOE;
            case FISH -> Items.FISHING_ROD;
            case FOLLOW, GUARD -> Items.IRON_SWORD;
            case STAY -> Items.AIR;
        };
        equipStack(EquipmentSlot.MAINHAND, new ItemStack(tool));
        updateName();
    }

    private void updateName() {
        setCustomName(Text.literal((isAqua() ? "Аква: " : "Бот: ") + mode.title));
        setCustomNameVisible(true);
    }

    /** Сообщение хозяину над панелью предметов. */
    void tellOwner(String message) {
        PlayerEntity player = getOwnerPlayer();
        if (player != null) {
            player.sendMessage(Text.literal("Бот: " + message), true);
        }
    }

    @Override
    public void tickMovement() {
        tickHandSwing();
        super.tickMovement();
    }

    @Override
    protected void mobTick() {
        super.mobTick();
        if (attackCooldown > 0) {
            attackCooldown--;
        }
        if (age % 60 == 0 && getHealth() < getMaxHealth()) {
            heal(1);
        }
        if (mode == BotMode.STAY) {
            return;
        }
        if (fight()) {
            return;
        }
        switch (mode) {
            case FOLLOW -> follow();
            case GUARD -> {
                if (age % 20 == 0 && work.distanceFromAnchor() > 3) {
                    work.returnToAnchor();
                }
            }
            default -> work.tick();
        }
    }

    /** true, если бот сейчас занят боем. */
    private boolean fight() {
        PlayerEntity player = getOwnerPlayer();
        // В рабочих режимах бот только защищается рядом с собой.
        double range = mode.isWork() ? 5 : FIGHT_RANGE;
        HostileEntity target = getWorld()
                .getEntitiesByClass(HostileEntity.class, getBoundingBox().expand(range),
                        enemy -> enemy.isAlive() && isEnemy(enemy, player) && canSee(enemy))
                .stream()
                .min(Comparator.comparingDouble((HostileEntity enemy) -> squaredDistanceTo(enemy)))
                .orElse(null);
        if (target == null) {
            return false;
        }
        if (!getMainHandStack().isOf(Items.IRON_SWORD)) {
            equipStack(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        }
        getLookControl().lookAt(target.getX(), target.getEyeY(), target.getZ());
        if (squaredDistanceTo(target) <= 6) {
            getNavigation().stop();
            if (attackCooldown == 0) {
                swingHand(Hand.MAIN_HAND);
                tryAttack(target);
                attackCooldown = 15;
            }
        } else if (age % 10 == 0) {
            getNavigation().startMovingTo(target, 1.15);
        }
        work.interrupted();
        return true;
    }

    private boolean isEnemy(HostileEntity enemy, PlayerEntity player) {
        boolean attacksUs = enemy.getTarget() == this || player != null && enemy.getTarget() == player;
        if (attacksUs) {
            return true;
        }
        // Крипера не трогаем (взрыв), нейтральных мобов не злим.
        return !(enemy instanceof CreeperEntity) && !(enemy instanceof Angerable);
    }

    private void follow() {
        PlayerEntity player = getOwnerPlayer();
        if (player == null || player.isSpectator()) {
            return;
        }
        double distance = squaredDistanceTo(player);
        if (distance > 24 * 24 && player.isOnGround()) {
            requestTeleport(player.getX(), player.getY(), player.getZ());
            getNavigation().stop();
        } else if (distance > 12) {
            if (age % 10 == 0) {
                getNavigation().startMovingTo(player, 1.1);
            }
        } else if (distance < 6) {
            getNavigation().stop();
        }
    }

    /** ПКМ: следующий режим. Shift + ПКМ: инвентарь. */
    @Override
    protected ActionResult interactMob(PlayerEntity player, Hand hand) {
        if (hand != Hand.MAIN_HAND) {
            return ActionResult.PASS;
        }
        if (!getWorld().isClient) {
            if (!isOwner(player)) {
                player.sendMessage(Text.literal("Это чужой бот"), true);
            } else if (player.isSneaking()) {
                player.openHandledScreen(new SimpleNamedScreenHandlerFactory(
                        (syncId, playerInventory, p) -> GenericContainerScreenHandler
                                .createGeneric9x3(syncId, playerInventory, inventory),
                        Text.literal("Инвентарь бота")));
            } else {
                setMode(mode.next());
                tellOwner(mode.title);
            }
        }
        return ActionResult.success(getWorld().isClient);
    }

    /** Хозяин не может случайно ранить своего бота. */
    @Override
    public boolean damage(DamageSource source, float amount) {
        if (source.getAttacker() instanceof PlayerEntity player && isOwner(player)) {
            return false;
        }
        return super.damage(source, amount);
    }

    @Override
    protected void dropInventory() {
        super.dropInventory();
        ItemScatterer.spawn(getWorld(), this, inventory);
        inventory.clear();
        dropItem(BotMod.CORE);
    }

    /** Команда /bot remove: бот превращается обратно в ядро. */
    public void dismantle() {
        ItemScatterer.spawn(getWorld(), this, inventory);
        inventory.clear();
        dropItem(BotMod.CORE);
        discard();
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        if (owner != null) {
            nbt.putUuid("BotOwner", owner);
        }
        nbt.putString("BotMode", mode.name());
        nbt.putBoolean("BotAqua", isAqua());
        work.write(nbt);
        DefaultedList<ItemStack> stacks = DefaultedList.ofSize(SLOTS, ItemStack.EMPTY);
        for (int i = 0; i < SLOTS; i++) {
            stacks.set(i, inventory.getStack(i));
        }
        NbtCompound items = new NbtCompound();
        Inventories.writeNbt(items, stacks, getWorld().getRegistryManager());
        nbt.put("BotItems", items);
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        if (nbt.containsUuid("BotOwner")) {
            owner = nbt.getUuid("BotOwner");
        }
        setAqua(nbt.getBoolean("BotAqua"));
        setMode(BotMode.byName(nbt.getString("BotMode")));
        work.read(nbt);
        DefaultedList<ItemStack> stacks = DefaultedList.ofSize(SLOTS, ItemStack.EMPTY);
        Inventories.readNbt(nbt.getCompound("BotItems"), stacks, getWorld().getRegistryManager());
        for (int i = 0; i < SLOTS; i++) {
            inventory.setStack(i, stacks.get(i));
        }
    }
}
