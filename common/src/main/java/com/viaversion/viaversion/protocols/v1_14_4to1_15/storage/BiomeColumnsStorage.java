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
package com.viaversion.viaversion.protocols.v1_14_4to1_15.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.ChunkPosition;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayDeque;
import org.checkerframework.checker.nullness.qual.Nullable;

/**
 * The biome of every block column of chunks on their way to a 26.4 client, from before they are reduced to the 4x4 cells of 1.15.
 * 26.4 clients store biomes per block again, so the chunk packet handler of 26.4 takes them from here when the same packet gets there.
 * Packets can be held back in between (while a client enters the configuration phase), so they are kept per chunk, in the order sent.
 * They are removed when taken and when joining a server, and are only used if they match the cells of the packet.
 */
public final class BiomeColumnsStorage implements StorableObject {

    // Far more chunks than a client keeps loaded, only reached if chunk packets are dropped on the way
    private static final int MAX_CHUNKS = 8192;
    private final Long2ObjectMap<ArrayDeque<int[]>> columns = new Long2ObjectOpenHashMap<>();

    /**
     * Adds the biome columns of a chunk sent to the client.
     *
     * @param chunkX  chunk x
     * @param chunkZ  chunk z
     * @param columns the 256 biome ids indexed by {@code z << 4 | x}
     */
    public void add(final int chunkX, final int chunkZ, final int[] columns) {
        if (this.columns.size() >= MAX_CHUNKS) {
            this.columns.clear();
        }
        this.columns.computeIfAbsent(ChunkPosition.chunkKey(chunkX, chunkZ), key -> new ArrayDeque<>(1)).add(columns);
    }

    /**
     * Removes and returns the biome columns of the oldest chunk packet with the given position.
     *
     * @param connection user connection
     * @param chunkX     chunk x
     * @param chunkZ     chunk z
     * @return the 256 biome ids indexed by {@code z << 4 | x}, or null if none are stored for the chunk
     */
    public static int @Nullable [] take(final UserConnection connection, final int chunkX, final int chunkZ) {
        final BiomeColumnsStorage storage = connection.get(BiomeColumnsStorage.class);
        if (storage == null) {
            return null;
        }

        final long key = ChunkPosition.chunkKey(chunkX, chunkZ);
        final ArrayDeque<int[]> queued = storage.columns.get(key);
        if (queued == null) {
            return null;
        }

        final int[] columns = queued.poll();
        if (queued.isEmpty()) {
            storage.columns.remove(key);
        }
        return columns;
    }

    public boolean isEmpty() {
        return columns.isEmpty();
    }
}
