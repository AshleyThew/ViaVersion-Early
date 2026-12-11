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
package com.viaversion.viaversion.protocols.v26_3to26_4.storage;

import com.viaversion.viaversion.api.minecraft.chunks.DataPalette;
import com.viaversion.viaversion.connection.ProtocolStorablesBase;
import com.viaversion.viaversion.protocols.v26_3to26_4.crypto.SessionKeys26_4;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.security.KeyPair;
import java.security.PublicKey;
import org.checkerframework.checker.nullness.qual.Nullable;

public final class ProtocolStorables26_4 extends ProtocolStorablesBase {

    public static final int OFF_HAND_SLOT = 40;

    private String username;
    private KeyExchange keyExchange;
    private SessionKeys26_4 sessionKeys;
    private byte[] pendingEncryptedSecretKey;
    private byte[] pendingEncryptedChallenge;
    private final Long2ObjectMap<DataPalette[]> biomeCells = new Long2ObjectOpenHashMap<>();
    private final LongSet pendingBiomeChunks = new LongLinkedOpenHashSet();
    private long biomeZoomSeed;
    private int selectedSlot;
    private boolean usingOffHand;
    private boolean usedItemReleases = true;
    private int knownHeldItems;
    private int releasingHeldItems;
    private int containerId = -1;
    private int containerSize;

    public long biomeZoomSeed() {
        return biomeZoomSeed;
    }

    public void setBiomeZoomSeed(final long biomeZoomSeed) {
        this.biomeZoomSeed = biomeZoomSeed;
    }

    /**
     * Returns the hotbar slot the player has selected, as last set by either side.
     *
     * @return selected hotbar slot
     */
    public int selectedSlot() {
        return selectedSlot;
    }

    public void setSelectedSlot(final int selectedSlot) {
        this.selectedSlot = selectedSlot;
    }

    /**
     * Returns whether the item the player last started using is in the off hand.
     *
     * @return whether the last used item is in the off hand
     */
    public boolean usingOffHand() {
        return usingOffHand;
    }

    public void setUsingOffHand(final boolean usingOffHand) {
        this.usingOffHand = usingOffHand;
    }

    /**
     * Returns whether the item the player last started using may do something when released, or is not known.
     *
     * @return whether the last used item may have release effects
     */
    public boolean usedItemReleases() {
        return usedItemReleases;
    }

    public void setUsedItemReleases(final boolean usedItemReleases) {
        this.usedItemReleases = usedItemReleases;
    }

    /**
     * Returns whether the item in a hotbar slot (0-8) or the off hand (40) is known and has no release effects.
     *
     * @param slot inventory slot
     * @return whether the item is known not to do anything when released
     */
    public boolean heldItemKnownNotReleasing(final int slot) {
        final int bit = heldItemBit(slot);
        return bit != 0 && (knownHeldItems & bit) != 0 && (releasingHeldItems & bit) == 0;
    }

    /**
     * Sets whether the item in an inventory slot has release effects, ignoring slots outside the hotbar and off hand.
     *
     * @param slot     inventory slot, 0-8 for the hotbar and 40 for the off hand
     * @param releases whether the item has release effects
     */
    public void setHeldItem(final int slot, final boolean releases) {
        final int bit = heldItemBit(slot);
        knownHeldItems |= bit;
        if (releases) {
            releasingHeldItems |= bit;
        } else {
            releasingHeldItems &= ~bit;
        }
    }

    public void forgetHeldItems() {
        knownHeldItems = 0;
    }

    public void swapHeldItemWithOffHand() {
        final int heldBit = heldItemBit(selectedSlot);
        final int offHandBit = heldItemBit(OFF_HAND_SLOT);
        if (heldBit == 0) {
            return;
        }

        final int known = knownHeldItems;
        final int releasing = releasingHeldItems;
        knownHeldItems = swapBits(known, heldBit, offHandBit);
        releasingHeldItems = swapBits(releasing, heldBit, offHandBit);
    }

    private static int swapBits(final int value, final int first, final int second) {
        int swapped = value & ~(first | second);
        if ((value & first) != 0) {
            swapped |= second;
        }
        if ((value & second) != 0) {
            swapped |= first;
        }
        return swapped;
    }

    private static int heldItemBit(final int slot) {
        if (slot >= 0 && slot < 9) {
            return 1 << slot;
        }
        return slot == OFF_HAND_SLOT ? 1 << 9 : 0;
    }

    /**
     * Returns the id of the open container other than the player inventory, -1 if none is known.
     *
     * @return open container id
     */
    public int containerId() {
        return containerId;
    }

    /**
     * Returns the number of slots of the open container, player inventory slots included.
     *
     * @return slot count
     */
    public int containerSize() {
        return containerSize;
    }

    public void setContainer(final int containerId, final int containerSize) {
        this.containerId = containerId;
        this.containerSize = containerSize;
    }

    public @Nullable String username() {
        return username;
    }

    public void setUsername(final String username) {
        this.username = username;
    }

    public @Nullable KeyExchange keyExchange() {
        return keyExchange;
    }

    public void setKeyExchange(final KeyExchange keyExchange) {
        this.keyExchange = keyExchange;
    }

    public @Nullable SessionKeys26_4 sessionKeys() {
        return sessionKeys;
    }

    public void setPendingEncryptionKey(final SessionKeys26_4 sessionKeys, final byte[] encryptedSecretKey, final byte[] encryptedChallenge) {
        this.sessionKeys = sessionKeys;
        this.pendingEncryptedSecretKey = encryptedSecretKey;
        this.pendingEncryptedChallenge = encryptedChallenge;
    }

    public boolean hasPendingEncryptionKey() {
        return pendingEncryptedSecretKey != null;
    }

    public byte @Nullable [] pendingEncryptedSecretKey() {
        return pendingEncryptedSecretKey;
    }

    public byte @Nullable [] pendingEncryptedChallenge() {
        return pendingEncryptedChallenge;
    }

    public void clearPendingEncryptionKey() {
        this.keyExchange = null;
        this.sessionKeys = null;
        this.pendingEncryptedSecretKey = null;
        this.pendingEncryptedChallenge = null;
    }

    /**
     * Key exchange done with the client.
     *
     * @param keyPair            own key pair sent to the client
     * @param salt               salt sent to the client
     * @param shouldAuthenticate whether authentication was requested
     * @param serverId           server id of the server's request
     * @param serverKey          public key of the server's request
     * @param challenge          challenge of the server's request
     */
    public record KeyExchange(KeyPair keyPair, long salt, boolean shouldAuthenticate, String serverId, PublicKey serverKey, byte[] challenge) {
    }

    public DataPalette @Nullable [] biomeCells(final int chunkX, final int chunkZ) {
        return biomeCells.get(chunkKey(chunkX, chunkZ));
    }

    public void setBiomeCells(final int chunkX, final int chunkZ, final DataPalette[] cells) {
        biomeCells.put(chunkKey(chunkX, chunkZ), cells);
    }

    public void removeBiomeCells(final int chunkX, final int chunkZ) {
        biomeCells.remove(chunkKey(chunkX, chunkZ));
    }

    public void clearBiomeCells() {
        biomeCells.clear();
    }

    /**
     * Marks the block biomes of a loaded chunk to be sent again, once for any number of changes until they are.
     *
     * @param chunkX chunk x
     * @param chunkZ chunk z
     * @return whether no other chunk was waiting, so sending them has to be scheduled
     */
    public boolean addPendingBiomeChunk(final int chunkX, final int chunkZ) {
        final boolean first = pendingBiomeChunks.isEmpty();
        pendingBiomeChunks.add(chunkKey(chunkX, chunkZ));
        return first;
    }

    /**
     * Removes a chunk from the ones waiting for their block biomes to be sent again, as they are being sent already.
     *
     * @param chunkX chunk x
     * @param chunkZ chunk z
     */
    public void removePendingBiomeChunk(final int chunkX, final int chunkZ) {
        if (!pendingBiomeChunks.isEmpty()) {
            pendingBiomeChunks.remove(chunkKey(chunkX, chunkZ));
        }
    }

    /**
     * Returns and forgets the chunks waiting for their block biomes to be sent again.
     *
     * @return chunk keys, x in the lower and z in the upper 32 bits
     */
    public long[] takePendingBiomeChunks() {
        final long[] chunks = pendingBiomeChunks.toLongArray();
        pendingBiomeChunks.clear();
        return chunks;
    }

    private static long chunkKey(final int chunkX, final int chunkZ) {
        return (long) chunkX & 0xFFFFFFFFL | ((long) chunkZ & 0xFFFFFFFFL) << 32;
    }
}
