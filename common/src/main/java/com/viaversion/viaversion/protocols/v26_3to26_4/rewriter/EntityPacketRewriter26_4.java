/*
 * This file is part of ViaVersion - https://github.com/ViaVersion/ViaVersion
 * Copyright (C) 2016-2026 ViaVersion and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.viaversion.viaversion.protocols.v26_3to26_4.rewriter;

import com.viaversion.viaversion.api.data.FullMappings;
import com.viaversion.viaversion.api.data.entity.TrackedEntity;
import com.viaversion.viaversion.api.minecraft.entities.EntityType;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_4;
import com.viaversion.viaversion.api.minecraft.entitydata.types.EntityDataTypes26_3;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.ItemBase;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPacket26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_3to26_4.Protocol26_3To26_4;
import com.viaversion.viaversion.protocols.v26_3to26_4.storage.HeadYawStorage;
import com.viaversion.viaversion.protocols.v26_3to26_4.storage.ProtocolStorables26_4;
import com.viaversion.viaversion.rewriter.EntityRewriter;
import org.checkerframework.checker.nullness.qual.Nullable;

public final class EntityPacketRewriter26_4 extends EntityRewriter<ClientboundPacket26_3, Protocol26_3To26_4> {

    private static final int ENTITY_PATHS_SUBSCRIPTION_ID = 5;
    private static final int RELEASE_USE_ITEM_ACTION = 6;
    private static final int CANCEL_USE_ITEM_ACTION = 7;
    private static final int SWAP_ITEM_WITH_OFFHAND_ACTION = 8;
    private static final int OFF_HAND = 1;
    private static final int HOTBAR_SLOTS = 9;
    private static final int CARRIED_ITEM_CONTAINER = -1;
    private static final int INVENTORY_MENU = 0;
    private static final int INVENTORY_MENU_HOTBAR = 36;
    private static final int INVENTORY_MENU_OFF_HAND = 45;
    private static final int PLAYER_INVENTORY_SLOTS = 36;
    private static final String[] RELEASING_ITEMS = {"minecraft:bow", "minecraft:crossbow", "minecraft:trident"};
    private ReleasingItems releasingItems;

    public EntityPacketRewriter26_4(final Protocol26_3To26_4 protocol) {
        super(protocol);
    }

    @Override
    public void registerPackets() {
        protocol.appendClientbound(ClientboundPackets26_3.RESPAWN, wrapper -> {
            wrapper.resetReader();

            wrapper.passthrough(Types.VAR_INT); // Dimension
            wrapper.passthrough(Types.STRING); // World

            storeBiomeZoomSeed(wrapper);
            wrapper.passthrough(Types.VAR_INT); // Gamemode
            wrapper.passthrough(Types.OPTIONAL_VAR_INT); // Previous gamemode
            wrapper.read(Types.BOOLEAN); // Debug
        });
        protocol.appendClientbound(ClientboundPackets26_3.LOGIN, wrapper -> {
            wrapper.resetReader();

            wrapper.passthrough(Types.INT); // Entity ID
            wrapper.passthrough(Types.BOOLEAN); // Hardcore
            wrapper.passthrough(Types.STRING_ARRAY); // World List
            wrapper.passthrough(Types.VAR_INT); // Max players
            wrapper.passthrough(Types.VAR_INT); // View distance
            wrapper.passthrough(Types.VAR_INT); // Simulation distance
            wrapper.passthrough(Types.BOOLEAN); // Reduced debug info
            wrapper.passthrough(Types.BOOLEAN); // Show death screen
            wrapper.passthrough(Types.BOOLEAN); // Limited crafting

            wrapper.passthrough(Types.VAR_INT);
            wrapper.passthrough(Types.STRING);

            storeBiomeZoomSeed(wrapper);
            wrapper.passthrough(Types.VAR_INT); // Gamemode
            wrapper.passthrough(Types.OPTIONAL_VAR_INT); // Previous gamemode
            wrapper.read(Types.BOOLEAN); // Debug

            // Possibly another server behind a proxy, it sends the inventory again
            final ProtocolStorables26_4 storables = storables(wrapper);
            storables.forgetHeldItems();
            storables.setContainer(-1, 0);
        });

        // Keep track of what cancelling the use of an item needs
        protocol.appendClientbound(ClientboundPackets26_3.SET_HELD_SLOT, wrapper -> {
            final int slot = wrapper.passthrough(Types.VAR_INT);
            storables(wrapper).setSelectedSlot(slot);
        });
        protocol.appendServerbound(ServerboundPackets26_3.SET_CARRIED_ITEM, wrapper -> {
            final short slot = wrapper.passthrough(Types.SHORT);
            storables(wrapper).setSelectedSlot(slot);
        });
        protocol.appendServerbound(ServerboundPackets26_3.USE_ITEM, wrapper -> {
            final int hand = wrapper.passthrough(Types.VAR_INT);
            final ProtocolStorables26_4 storables = storables(wrapper);
            storables.setUsingOffHand(hand == OFF_HAND);
            storables.setUsedItemReleases(!storables.heldItemKnownNotReleasing(hand == OFF_HAND ? ProtocolStorables26_4.OFF_HAND_SLOT : storables.selectedSlot()));
        });
        registerHeldItemTracking();

        protocol.registerServerbound(ServerboundPackets26_3.PLAYER_ACTION, wrapper -> {
            final int action = wrapper.read(Types.VAR_INT);
            if (action != CANCEL_USE_ITEM_ACTION) {
                if (action == SWAP_ITEM_WITH_OFFHAND_ACTION) {
                    storables(wrapper).swapHeldItemWithOffHand();
                }
                wrapper.write(Types.VAR_INT, action > CANCEL_USE_ITEM_ACTION ? action - 1 : action);
                return;
            }

            // Sent when pausing the game, the server only stops using the item. Dropping it leaves older servers using it,
            // and releasing it only stops using items that do nothing when released, which is all but bows, crossbows and tridents
            final ProtocolStorables26_4 storables = storables(wrapper);
            if (!storables.usedItemReleases()) {
                wrapper.write(Types.VAR_INT, RELEASE_USE_ITEM_ACTION);
                return;
            }

            // 1.16 and newer servers stop using an item in the main hand when the selected slot changes, so select another one and back.
            // Nothing else stops the use of the others without side effects, it goes on until released
            if (storables.usingOffHand() || wrapper.user().getProtocolInfo().serverProtocolVersion().olderThan(ProtocolVersion.v1_16)) {
                wrapper.cancel();
                return;
            }

            final int slot = storables.selectedSlot();
            final PacketWrapper selectOther = wrapper.create(ServerboundPackets26_3.SET_CARRIED_ITEM);
            selectOther.write(Types.SHORT, (short) ((slot + 1) % HOTBAR_SLOTS));
            selectOther.sendToServer(Protocol26_3To26_4.class);

            wrapper.clearPacket();
            wrapper.setPacketType(ServerboundPackets26_3.SET_CARRIED_ITEM);
            wrapper.write(Types.SHORT, (short) slot);
        });

        protocol.registerClientbound(ClientboundPackets26_3.MOVE_ENTITY_POS, this::handleVecDelta);
        protocol.registerClientbound(ClientboundPackets26_3.MOVE_ENTITY_POS_ROT, this::handleVecDelta);
        protocol.registerClientbound(ClientboundPackets26_3.ENTITY_POSITION_SYNC, wrapper -> {
            final int entityId = wrapper.passthrough(Types.VAR_INT);
            final int pathType = wrapper.passthrough(Types.VAR_INT);
            if (pathType == 1) { // Stepped path
                final int steps = wrapper.passthrough(Types.VAR_INT);
                for (int i = 0; i < steps; i++) {
                    wrapper.passthrough(Types.DOUBLE); // X
                    wrapper.passthrough(Types.DOUBLE); // Y
                    wrapper.passthrough(Types.DOUBLE); // Z
                    wrapper.passthrough(Types.VAR_INT); // Ticks
                }
                wrapper.write(Types.BOOLEAN, false); // Start immediately
            } else {
                wrapper.passthrough(Types.DOUBLE); // X
                wrapper.passthrough(Types.DOUBLE); // Y
                wrapper.passthrough(Types.DOUBLE); // Z
            }

            final float yRot = wrapper.passthrough(Types.FLOAT);
            wrapper.passthrough(Types.FLOAT); // X rot

            // Write the last head rotation sent, fall back to body rotation
            final TrackedEntity entity = tracker(wrapper.user()).entity(entityId);
            final HeadYawStorage headYawStorage = entity != null ? entity.get(HeadYawStorage.class) : null;
            wrapper.write(Types.FLOAT, headYawStorage != null ? headYawStorage.headYaw() * 360F / 256F : yRot); // Y head rot
        });

        protocol.appendClientbound(ClientboundPackets26_3.ADD_ENTITY, wrapper -> {
            final int entityId = wrapper.get(Types.VAR_INT, 0);
            final byte headYaw = wrapper.get(Types.BYTE, 2);
            storeHeadYaw(wrapper, entityId, headYaw);
        });
        protocol.registerClientbound(ClientboundPackets26_3.ROTATE_HEAD, wrapper -> {
            final int entityId = wrapper.passthrough(Types.VAR_INT);
            final byte headYaw = wrapper.passthrough(Types.BYTE);
            storeHeadYaw(wrapper, entityId, headYaw);
        });

        protocol.registerClientbound(ClientboundPackets26_3.DEBUG_ENTITY_VALUE, wrapper -> {
            wrapper.passthrough(Types.VAR_INT); // Entity id
            final int subscriptionId = wrapper.passthrough(Types.VAR_INT);
            final boolean hasValue = wrapper.passthrough(Types.BOOLEAN);
            if (hasValue && subscriptionId == ENTITY_PATHS_SUBSCRIPTION_ID) {
                wrapper.passthroughAll(); // Path and max node distance
                wrapper.write(Types.VAR_INT, 0); // Stuck countdown
            }
        });
    }

    /**
     * Tracks whether the items in the hotbar and off hand do something when released, for cancelling their use.
     */
    private void registerHeldItemTracking() {
        protocol.appendClientbound(ClientboundPackets26_3.CONTAINER_SET_CONTENT, wrapper -> {
            if (wrapper.isCancelled()) {
                return;
            }

            final int containerId = wrapper.get(Types.VAR_INT, 0);
            final Item[] items = wrapper.get(protocol.mappedTypes().itemArray(), 0);
            final ProtocolStorables26_4 storables = storables(wrapper);
            if (containerId != INVENTORY_MENU) {
                storables.setContainer(containerId, items.length);
            }
            for (int slot = 0; slot < items.length; slot++) {
                setHeldItem(storables, containerId, slot, items[slot], true);
            }
        });
        protocol.appendClientbound(ClientboundPackets26_3.CONTAINER_SET_SLOT, wrapper -> {
            if (wrapper.isCancelled()) {
                return;
            }

            final int containerId = wrapper.get(Types.VAR_INT, 0);
            if (containerId == CARRIED_ITEM_CONTAINER) {
                return;
            }

            final short slot = wrapper.get(Types.SHORT, 0);
            setHeldItem(storables(wrapper), containerId, slot, wrapper.get(protocol.mappedTypes().item(), 0), true);
        });
        protocol.appendClientbound(ClientboundPackets26_3.SET_PLAYER_INVENTORY, wrapper -> {
            if (wrapper.isCancelled()) {
                return;
            }

            final int slot = wrapper.get(Types.VAR_INT, 0);
            final Item item = wrapper.get(protocol.mappedTypes().item(), 0);
            storables(wrapper).setHeldItem(slot, item != null && releasesOnUse(item.identifier(), true));
        });
        protocol.appendClientbound(ClientboundPackets26_3.OPEN_SCREEN, wrapper -> storables(wrapper).setContainer(wrapper.get(Types.VAR_INT, 0), 0));
        protocol.appendClientbound(ClientboundPackets26_3.CONTAINER_CLOSE, wrapper -> storables(wrapper).setContainer(-1, 0));
        protocol.appendServerbound(ServerboundPackets26_3.CONTAINER_CLOSE, wrapper -> storables(wrapper).setContainer(-1, 0));

        // Changes the client makes itself
        protocol.appendServerbound(ServerboundPackets26_3.CONTAINER_CLICK, wrapper -> {
            if (wrapper.isCancelled()) {
                return;
            }

            final int containerId = wrapper.get(Types.VAR_INT, 0);
            final int changedSlots = wrapper.get(Types.VAR_INT, 3);
            final ProtocolStorables26_4 storables = storables(wrapper);
            for (int i = 0; i < changedSlots; i++) {
                setHeldItem(storables, containerId, wrapper.get(Types.SHORT, i + 1), wrapper.get(Types.HASHED_ITEM, i), false);
            }
        });
        protocol.appendServerbound(ServerboundPackets26_3.SET_CREATIVE_MODE_SLOT, wrapper -> {
            if (wrapper.isCancelled()) {
                // Not in creative mode
                return;
            }

            final short slot = wrapper.get(Types.SHORT, 0);
            setHeldItem(storables(wrapper), INVENTORY_MENU, slot, wrapper.get(protocol.types().lengthPrefixedItem(), 0), false);
        });
    }

    private void setHeldItem(final ProtocolStorables26_4 storables, final int containerId, final int slot, final @Nullable ItemBase item, final boolean mapped) {
        final int inventorySlot;
        if (containerId == INVENTORY_MENU) {
            if (slot >= INVENTORY_MENU_HOTBAR && slot < INVENTORY_MENU_HOTBAR + HOTBAR_SLOTS) {
                inventorySlot = slot - INVENTORY_MENU_HOTBAR;
            } else if (slot == INVENTORY_MENU_OFF_HAND) {
                inventorySlot = ProtocolStorables26_4.OFF_HAND_SLOT;
            } else {
                return;
            }
        } else if (containerId == storables.containerId() && storables.containerSize() != 0) {
            // Other menus end with the player inventory, the hotbar last, unless they have no player inventory at all
            final int size = storables.containerSize();
            if (size <= PLAYER_INVENTORY_SLOTS || slot < size - HOTBAR_SLOTS || slot >= size) {
                return;
            }
            inventorySlot = slot - (size - HOTBAR_SLOTS);
        } else {
            // Unknown layout, the hotbar might have changed
            storables.forgetHeldItems();
            return;
        }
        storables.setHeldItem(inventorySlot, item != null && item.amount() > 0 && releasesOnUse(item.identifier(), mapped));
    }

    private boolean releasesOnUse(final int id, final boolean mapped) {
        ReleasingItems items = releasingItems;
        if (items == null) {
            final FullMappings mappings = protocol.getMappingData().getFullItemMappings();
            final int[] ids = new int[RELEASING_ITEMS.length];
            final int[] mappedIds = new int[RELEASING_ITEMS.length];
            for (int i = 0; i < RELEASING_ITEMS.length; i++) {
                ids[i] = mappings.id(RELEASING_ITEMS[i]);
                mappedIds[i] = mappings.mappedId(RELEASING_ITEMS[i]);
            }
            items = releasingItems = new ReleasingItems(ids, mappedIds);
        }
        for (final int releasingId : mapped ? items.mappedIds() : items.ids()) {
            if (id == releasingId) {
                return true;
            }
        }
        return false;
    }

    /**
     * Ids of the items that do something when released, in the server's and the client's numbering.
     */
    private record ReleasingItems(int[] ids, int[] mappedIds) {
    }

    private ProtocolStorables26_4 storables(final PacketWrapper wrapper) {
        return wrapper.user().storables(protocol);
    }

    private void storeHeadYaw(final PacketWrapper wrapper, final int entityId, final byte headYaw) {
        final TrackedEntity entity = tracker(wrapper.user()).entity(entityId);
        if (entity == null) {
            return;
        }

        final HeadYawStorage headYawStorage = entity.get(HeadYawStorage.class);
        if (headYawStorage != null) {
            headYawStorage.setHeadYaw(headYaw);
        } else {
            entity.put(new HeadYawStorage(headYaw));
        }
    }

    private void storeBiomeZoomSeed(final PacketWrapper wrapper) {
        final long seed = wrapper.read(Types.LONG);
        final ProtocolStorables26_4 storables = wrapper.user().storables(protocol);
        storables.setBiomeZoomSeed(seed);
        storables.clearBiomeCells();
    }

    private void handleVecDelta(final PacketWrapper wrapper) {
        wrapper.passthrough(Types.VAR_INT); // Entity ID

        final int flags = wrapper.passthrough(Types.VAR_INT);
        if ((flags >> 1) != 0) {
            wrapper.write(Types.BOOLEAN, false); // Start immediately
        }
    }

    @Override
    protected void registerRewrites() {
        final EntityDataTypes26_3 entityDataTypes = protocol.mappedTypes().entityDataTypes();
        dataTypeMapper().register();
        registerEntityDataTypeHandler(
            entityDataTypes.itemType,
            entityDataTypes.blockStateType,
            entityDataTypes.optionalBlockStateType,
            entityDataTypes.particleType,
            entityDataTypes.particlesType,
            entityDataTypes.componentType,
            entityDataTypes.optionalComponentType
        );

        filter().type(EntityTypes26_4.ZOMBIE).addIndex(19); // Frotsbite conversion
    }

    @Override
    public EntityType typeFromId(final int type) {
        return EntityTypes26_4.getTypeFromId(type);
    }
}
