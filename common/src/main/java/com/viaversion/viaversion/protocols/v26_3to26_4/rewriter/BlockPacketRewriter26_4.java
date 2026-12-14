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
import com.viaversion.viaversion.api.minecraft.chunks.*;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.chunk.ChunkBiomesType1_21_5;
import com.viaversion.viaversion.api.type.types.chunk.ChunkBiomesType26_4;
import com.viaversion.viaversion.api.type.types.chunk.ChunkType26_1;
import com.viaversion.viaversion.api.type.types.chunk.ChunkType26_4;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPacket26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_3to26_4.Protocol26_3To26_4;
import com.viaversion.viaversion.protocols.v26_3to26_4.data.BlockBiomes26_4;
import com.viaversion.viaversion.protocols.v26_3to26_4.packet.ClientboundPackets26_4;
import com.viaversion.viaversion.protocols.v26_3to26_4.storage.ProtocolStorables26_4;
import com.viaversion.viaversion.rewriter.block.BlockRewriter1_21_5;
import com.viaversion.viaversion.util.CompactArrayUtil;
import com.viaversion.viaversion.util.MathUtil;
import io.netty.channel.Channel;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;


/**
 * Biomes are stored for every block instead of in cells of 4x4x4 blocks. With emulate-26_3-biome-zoom, blocks take their
 * biome from the cell the 26.3 client would have picked, including cells of neighbouring chunks, so the cells of loaded chunks
 * are kept around and neighbours are sent again when cells they read change.
 * <p>
 * Servers older than 1.15 have a biome per block column. The 1.15 conversion passes those through for 26.4 clients, and they are used as they are.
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
                    expandBiomes(wrapper.passthroughAndMap(biomesType, newBiomesType));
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
        final DataPalette[] cells = new DataPalette[sections.length];
        for (int i = 0; i < sections.length; i++) {
            cells[i] = sections[i].palette(PaletteType.BIOMES);
        }

        final boolean columns = connection.getProtocolInfo().serverProtocolVersion().olderThan(ProtocolVersion.v1_15);
        if (columns || !Via.getConfig().emulate26_3BiomeZoom()) {
            if (columns) {
                expandBiomes1_15(cells);
            } else {
                expandBiomes(cells);
            }
            for (int i = 0; i < sections.length; i++) {
                sections[i].addPalette(PaletteType.BIOMES, cells[i]);
            }
            return chunk;
        }

        final ProtocolStorables26_4 storables = connection.storables(protocol);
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

    // Biomes are now sent per block instead of 4x4x4 quarts...
    // Which means 16x the amount of biome data sent whenever it isn't a single value storage!
    private static void expandBiomes(final DataPalette[] biomes) {
        byte[] indexes = null;
        for (int section = 0; section < biomes.length; section++) {
            final DataPalette quarts = biomes[section];
            final int paletteSize = quarts.size();
            final DataPaletteImpl expanded = new DataPaletteImpl(ChunkSection.SIZE, paletteSize);
            for (int i = 0; i < paletteSize; i++) {
                expanded.addId(quarts.idByIndex(i));
            }
            biomes[section] = expanded;
            if (paletteSize <= 1) {
                continue;
            }

            if (indexes == null) {
                indexes = new byte[ChunkSection.SIZE];
            }

            // Fill by quarts instead of reading it block by block
            for (int quartY = 0; quartY < 4; quartY++) {
                final int layerStart = quartY << 10;
                for (int quartZ = 0; quartZ < 4; quartZ++) {
                    final int rowStart = layerStart | quartZ << 6;
                    for (int quartX = 0; quartX < 4; quartX++) {
                        final int start = rowStart | quartX << 2;
                        Arrays.fill(indexes, start, start + 4, (byte) quarts.paletteIndexAt(quarts.index(quartX, quartY, quartZ)));
                    }
                    for (int z = 1; z < 4; z++) {
                        System.arraycopy(indexes, rowStart, indexes, rowStart + (z << 4), 16);
                    }
                }
                for (int y = 1; y < 4; y++) {
                    System.arraycopy(indexes, layerStart, indexes, layerStart + (y << 8), 256);
                }
            }
            setPaletteIndexes(expanded, indexes);
        }
    }

    // <1.15 biomes are one per column, we save the columns in the 1.15 rewriter, so we can expand them here.
    // This operates on the whole chunk instead of specific sections
    private static void expandBiomes1_15(final DataPalette[] sections) {
        // 1.15 rewriter copies 256 entries and the source palettes are 64 entries each
        final IntArrayList ids = new IntArrayList(4);
        final byte[] columns = new byte[256];
        for (int column = 0; column < 256; column++) {
            final int id = sections[column >> 6].idAt(column & 63);
            int index = ids.indexOf(id);
            if (index == -1) {
                index = ids.size();
                ids.add(id);
            }
            columns[column] = (byte) index;
        }

        // palettes are identical in each section because 1.14 only has column-wise data, so just replicate them
        final int size = ids.size();
        final int bitsPerValue = MathUtil.ceilLog2(size);
        long[] packed = null;
        if (size > 1) {
            final byte[] indexes = new byte[ChunkSection.SIZE];
            for (int y = 0; y < 16; y++) {
                System.arraycopy(columns, 0, indexes, y << 8, 256);
            }
            packed = pack(indexes, bitsPerValue);
        }

        for (int i = 0; i < sections.length; i++) {
            final DataPaletteImpl section = new DataPaletteImpl(ChunkSection.SIZE, size);
            for (int j = 0; j < size; j++) {
                section.addId(ids.getInt(j));
            }
            if (packed != null) {
                section.setPaletteIndexes(packed, bitsPerValue, 64 / bitsPerValue);
            }
            sections[i] = section;
        }
    }

    // Pack immediately to avoid expanding the storage
    private static void setPaletteIndexes(final DataPaletteImpl palette, final byte[] indexes) {
        final int bitsPerValue = MathUtil.ceilLog2(palette.size());
        palette.setPaletteIndexes(pack(indexes, bitsPerValue), bitsPerValue, 64 / bitsPerValue);
    }

    private static long[] pack(final byte[] indexes, final int bitsPerValue) {
        final int valuesPerLong = 64 / bitsPerValue;
        final long[] packed = new long[(ChunkSection.SIZE + valuesPerLong - 1) / valuesPerLong];
        CompactArrayUtil.packWithPadding(indexes, packed, bitsPerValue);
        return packed;
    }
}
