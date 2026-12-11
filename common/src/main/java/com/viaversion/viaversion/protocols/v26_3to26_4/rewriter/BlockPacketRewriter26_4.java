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

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.data.entity.EntityTracker;
import com.viaversion.viaversion.api.minecraft.ChunkPosition;
import com.viaversion.viaversion.api.minecraft.chunks.Chunk;
import com.viaversion.viaversion.api.minecraft.chunks.ChunkSection;
import com.viaversion.viaversion.api.minecraft.chunks.DataPalette;
import com.viaversion.viaversion.api.minecraft.chunks.DataPaletteImpl;
import com.viaversion.viaversion.api.minecraft.chunks.PaletteType;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.chunk.ChunkBiomesType1_21_5;
import com.viaversion.viaversion.api.type.types.chunk.ChunkBiomesType26_4;
import com.viaversion.viaversion.api.type.types.chunk.ChunkType26_1;
import com.viaversion.viaversion.api.type.types.chunk.ChunkType26_4;
import com.viaversion.viaversion.protocols.v1_14_4to1_15.storage.BiomeColumnsStorage;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPacket26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_3to26_4.Protocol26_3To26_4;
import com.viaversion.viaversion.protocols.v26_3to26_4.data.BlockBiomes26_4;
import com.viaversion.viaversion.protocols.v26_3to26_4.packet.ClientboundPackets26_4;
import com.viaversion.viaversion.protocols.v26_3to26_4.storage.ProtocolStorables26_4;
import com.viaversion.viaversion.rewriter.block.BlockRewriter1_21_5;
import com.viaversion.viaversion.util.MathUtil;
import io.netty.channel.Channel;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;


/**
 * Biomes are stored for every block instead of in cells of 4x4x4 blocks. With emulate-26_3-biome-zoom, blocks take their
 * biome from the cell the 26.3 client would have picked, including cells of neighbouring chunks, so the cells of loaded chunks
 * are kept around and neighbours are sent again when cells they read change.
 * <p>
 * Servers older than 1.15 have a biome per block column. Those are kept from before the 1.15 conversion and used as they are.
 */
public final class BlockPacketRewriter26_4 extends BlockRewriter1_21_5<ClientboundPacket26_3> {

    public BlockPacketRewriter26_4(final Protocol26_3To26_4 protocol) {
        super(protocol, ChunkType26_1::new, ChunkType26_4::new);
    }

    public void registerChunksBiomes(final ClientboundPacket26_3 packetType) {
        protocol.registerClientbound(packetType, wrapper -> {
            final EntityTracker tracker = protocol.getEntityRewriter().tracker(wrapper.user());
            final int globalPaletteBiomeBits = MathUtil.ceilLog2(tracker.biomesSent());
            final Type<DataPalette[]> biomesType = new ChunkBiomesType1_21_5(tracker.currentWorldSectionHeight(), globalPaletteBiomeBits);
            if (!Via.getConfig().emulate26_3BiomeZoom()) {
                final Type<DataPalette[]> newBiomesType = new ChunkBiomesType26_4(tracker.currentWorldSectionHeight(), globalPaletteBiomeBits);
                final int size = wrapper.passthrough(Types.VAR_INT);
                for (int i = 0; i < size; i++) {
                    wrapper.passthrough(Types.CHUNK_POSITION);
                    final DataPalette[] biomes = wrapper.passthroughAndMap(biomesType, newBiomesType);
                    for (int j = 0; j < biomes.length; j++) {
                        biomes[j] = expandBiomes(biomes[j]);
                    }
                }
                return;
            }

            final ProtocolStorables26_4 storables = wrapper.user().storables(protocol);
            final Set<ChunkPosition> changedChunks = new LinkedHashSet<>();
            final List<ChunkPosition> changedNeighbours = new ArrayList<>();
            final int size = wrapper.read(Types.VAR_INT);
            for (int i = 0; i < size; i++) {
                final ChunkPosition position = wrapper.read(Types.CHUNK_POSITION);
                final DataPalette[] cells = wrapper.read(biomesType);
                final DataPalette[] oldCells = storables.biomeCells(position.chunkX(), position.chunkZ());
                if (oldCells == null) {
                    // Not loaded, the client ignores it as well
                    continue;
                }

                storables.setBiomeCells(position.chunkX(), position.chunkZ(), cells);
                changedChunks.add(position);

                // Blocks along the border of the neighbours change with them, if the cells they read changed
                for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
                    for (int offsetX = -1; offsetX <= 1; offsetX++) {
                        if ((offsetX != 0 || offsetZ != 0)
                            && storables.biomeCells(position.chunkX() + offsetX, position.chunkZ() + offsetZ) != null
                            && BlockBiomes26_4.bordersChanged(oldCells, cells, offsetX, offsetZ)) {
                            changedNeighbours.add(new ChunkPosition(position.chunkX() + offsetX, position.chunkZ() + offsetZ));
                        }
                    }
                }
            }

            changedNeighbours.removeAll(changedChunks);
            resendBlockBiomes(wrapper.user(), changedNeighbours);
            if (changedChunks.isEmpty()) {
                wrapper.cancel();
                return;
            }
            writeBlockBiomes(wrapper, new ArrayList<>(changedChunks));
        });

        protocol.registerClientbound(ClientboundPackets26_3.FORGET_LEVEL_CHUNK, wrapper -> {
            final ChunkPosition position = wrapper.passthrough(Types.CHUNK_POSITION);
            final ProtocolStorables26_4 storables = wrapper.user().storables(protocol);
            storables.removeBiomeCells(position.chunkX(), position.chunkZ());
        });
    }

    @Override
    public Chunk handleChunk1_18(final PacketWrapper wrapper) {
        final Chunk chunk = super.handleChunk1_18(wrapper);
        final ChunkSection[] sections = chunk.getSections();
        final UserConnection connection = wrapper.user();
        if (connection.getProtocolInfo().serverProtocolVersion().olderThan(ProtocolVersion.v1_15)) {
            // Columns of packets dropped on the way do not match, skip them
            int[] columns;
            do {
                columns = BiomeColumnsStorage.take(connection, chunk.getX(), chunk.getZ());
            } while (columns != null && sections.length != 0 && !matchesCells(sections[0].palette(PaletteType.BIOMES), columns));
            if (columns != null) {
                setBiomeColumns(sections, columns);
                return chunk;
            }
        }

        if (!Via.getConfig().emulate26_3BiomeZoom()) {
            for (final ChunkSection section : sections) {
                section.addPalette(PaletteType.BIOMES, expandBiomes(section.palette(PaletteType.BIOMES)));
            }
            return chunk;
        }

        final ProtocolStorables26_4 storables = connection.storables(protocol);
        final DataPalette[] cells = new DataPalette[sections.length];
        for (int i = 0; i < sections.length; i++) {
            cells[i] = sections[i].palette(PaletteType.BIOMES);
        }
        storables.setBiomeCells(chunk.getX(), chunk.getZ(), cells);

        final DataPalette[] blockBiomes = toBlockBiomes(connection, chunk.getX(), chunk.getZ());
        for (int i = 0; i < sections.length; i++) {
            sections[i].addPalette(PaletteType.BIOMES, blockBiomes[i]);
        }

        // Loaded neighbours had to do without the cells of this chunk so far
        storables.removePendingBiomeChunk(chunk.getX(), chunk.getZ());
        List<ChunkPosition> changedNeighbours = null;
        for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
            for (int offsetX = -1; offsetX <= 1; offsetX++) {
                if (offsetX == 0 && offsetZ == 0) {
                    continue;
                }

                final DataPalette[] neighbourCells = storables.biomeCells(chunk.getX() + offsetX, chunk.getZ() + offsetZ);
                if (neighbourCells != null && BlockBiomes26_4.affectsBlockBiomes(neighbourCells, cells, -offsetX, -offsetZ)) {
                    if (changedNeighbours == null) {
                        changedNeighbours = new ArrayList<>();
                    }
                    changedNeighbours.add(new ChunkPosition(chunk.getX() + offsetX, chunk.getZ() + offsetZ));
                }
            }
        }

        if (changedNeighbours != null) {
            resendBlockBiomes(connection, changedNeighbours);
        }
        return chunk;
    }

    /**
     * Sends the block biomes of loaded chunks again after the packets already queued for the connection.
     * A chunk changed again before that is only sent once, so a burst of chunks or biome changes resolves every neighbour once
     * instead of once per change. They are resolved when sent, from the cells known by then.
     */
    private void resendBlockBiomes(final UserConnection connection, final List<ChunkPosition> chunks) {
        if (chunks.isEmpty()) {
            return;
        }

        final Channel channel = connection.getChannel();
        if (channel == null) {
            final PacketWrapper biomesPacket = PacketWrapper.create(ClientboundPackets26_4.CHUNKS_BIOMES, connection);
            writeBlockBiomes(biomesPacket, chunks);
            biomesPacket.scheduleSend(Protocol26_3To26_4.class);
            return;
        }

        final ProtocolStorables26_4 storables = connection.storables(protocol);
        boolean schedule = false;
        for (final ChunkPosition position : chunks) {
            schedule |= storables.addPendingBiomeChunk(position.chunkX(), position.chunkZ());
        }
        if (schedule) {
            channel.eventLoop().execute(() -> sendPendingBlockBiomes(connection));
        }
    }

    private void sendPendingBlockBiomes(final UserConnection connection) {
        final ProtocolInfo info = connection.getProtocolInfo();
        if (!info.getPipeline().contains(Protocol26_3To26_4.class)) {
            return;
        }

        final ProtocolStorables26_4 storables = connection.storables(protocol);
        final long[] keys = storables.takePendingBiomeChunks();
        if (info.getServerState() != State.PLAY || !connection.getChannel().isActive()) {
            return;
        }

        final List<ChunkPosition> chunks = new ArrayList<>(keys.length);
        for (final long key : keys) {
            final int chunkX = (int) key;
            final int chunkZ = (int) (key >>> 32);
            // Unloaded or loaded again in the meantime, the client has the latest biomes already
            if (storables.biomeCells(chunkX, chunkZ) != null) {
                chunks.add(new ChunkPosition(chunkX, chunkZ));
            }
        }
        if (chunks.isEmpty()) {
            return;
        }

        try {
            final PacketWrapper biomesPacket = PacketWrapper.create(ClientboundPackets26_4.CHUNKS_BIOMES, connection);
            writeBlockBiomes(biomesPacket, chunks);
            biomesPacket.send(Protocol26_3To26_4.class);
        } catch (final Exception e) {
            protocol.getLogger().log(Level.WARNING, "Failed to send the biomes of neighbouring chunks", e);
        }
    }

    private void writeBlockBiomes(final PacketWrapper wrapper, final List<ChunkPosition> chunks) {
        final EntityTracker tracker = protocol.getEntityRewriter().tracker(wrapper.user());
        final ProtocolStorables26_4 storables = wrapper.user().storables(protocol);
        final Type<DataPalette[]> biomesType = new ChunkBiomesType26_4(tracker.currentWorldSectionHeight(), MathUtil.ceilLog2(tracker.biomesSent()));
        wrapper.write(Types.VAR_INT, chunks.size());
        for (final ChunkPosition position : chunks) {
            storables.removePendingBiomeChunk(position.chunkX(), position.chunkZ());
            wrapper.write(Types.CHUNK_POSITION, position);
            wrapper.write(biomesType, toBlockBiomes(wrapper.user(), position.chunkX(), position.chunkZ()));
        }
    }

    private DataPalette[] toBlockBiomes(final UserConnection connection, final int chunkX, final int chunkZ) {
        final EntityTracker tracker = protocol.getEntityRewriter().tracker(connection);
        final ProtocolStorables26_4 storables = connection.storables(protocol);
        final DataPalette[][] chunks = new DataPalette[9][];
        for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
            for (int offsetX = -1; offsetX <= 1; offsetX++) {
                chunks[(offsetZ + 1) * 3 + offsetX + 1] = storables.biomeCells(chunkX + offsetX, chunkZ + offsetZ);
            }
        }
        return BlockBiomes26_4.toBlockBiomes(chunks, chunkX, chunkZ, tracker.currentMinY() >> 4, storables.biomeZoomSeed());
    }

    /**
     * Returns whether the columns belong to the cells, which 1.15 took from the middle column of each.
     *
     * @param cells   biome cells of a section
     * @param columns biome ids indexed by {@code z << 4 | x}
     * @return whether the columns match the cells
     */
    private static boolean matchesCells(final DataPalette cells, final int[] columns) {
        for (int cellZ = 0; cellZ < 4; cellZ++) {
            for (int cellX = 0; cellX < 4; cellX++) {
                final int column = columns[(cellZ << 2 | 2) << 4 | cellX << 2 | 2];
                if (cells.idAt(cells.index(cellX, 0, cellZ)) != (column != -1 ? column : 0)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Fills every section with the biomes of the block columns.
     *
     * @param sections chunk sections
     * @param columns  biome ids indexed by {@code z << 4 | x}
     */
    private static void setBiomeColumns(final ChunkSection[] sections, final int[] columns) {
        final IntList ids = new IntArrayList(1);
        final byte[] paletteIndexes = new byte[columns.length];
        for (int i = 0; i < columns.length; i++) {
            // Also catch invalid biomes with id -1, as when converting to 1.18
            final int id = columns[i] != -1 ? columns[i] : 0;
            int paletteIndex = ids.indexOf(id);
            if (paletteIndex == -1) {
                paletteIndex = ids.size();
                ids.add(id);
            }
            paletteIndexes[i] = (byte) paletteIndex;
        }

        for (final ChunkSection section : sections) {
            final DataPaletteImpl biomes = new DataPaletteImpl(ChunkSection.SIZE, ids.size());
            for (int i = 0; i < ids.size(); i++) {
                biomes.addId(ids.getInt(i));
            }
            if (ids.size() > 1) {
                for (int y = 0; y < 16; y++) {
                    for (int column = 0; column < columns.length; column++) {
                        biomes.setPaletteIndexAt(biomes.index(column & 15, y, column >> 4), paletteIndexes[column] & 0xFF);
                    }
                }
            }
            section.addPalette(PaletteType.BIOMES, biomes);
        }
    }

    // Biomes are now sent per block instead of 4x4x4 quarts...
    // Which means 16x the amount of biome data sent whenever it isn't a single value storage!
    private static DataPalette expandBiomes(final DataPalette biomes) {
        final int paletteSize = biomes.size();
        final DataPaletteImpl expanded = new DataPaletteImpl(ChunkSection.SIZE, paletteSize);
        for (int i = 0; i < paletteSize; i++) {
            expanded.addId(biomes.idByIndex(i));
        }

        if (paletteSize == 1) {
            return expanded;
        }

        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    expanded.setPaletteIndexAt(expanded.index(x, y, z), biomes.paletteIndexAt(biomes.index(x >> 2, y >> 2, z >> 2)));
                }
            }
        }
        return expanded;
    }
}
