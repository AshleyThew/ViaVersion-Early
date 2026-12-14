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
package com.viaversion.viaversion.common.protocol;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.data.entity.EntityTracker;
import com.viaversion.viaversion.api.minecraft.chunks.BaseChunk;
import com.viaversion.viaversion.api.minecraft.chunks.Chunk;
import com.viaversion.viaversion.api.minecraft.chunks.Chunk1_21_5;
import com.viaversion.viaversion.api.minecraft.chunks.ChunkSection;
import com.viaversion.viaversion.api.minecraft.chunks.ChunkSectionImpl;
import com.viaversion.viaversion.api.minecraft.chunks.DataPalette;
import com.viaversion.viaversion.api.minecraft.chunks.DataPaletteImpl;
import com.viaversion.viaversion.api.minecraft.chunks.Heightmap;
import com.viaversion.viaversion.api.minecraft.chunks.PaletteType;
import com.viaversion.viaversion.api.protocol.packet.Direction;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.types.chunk.ChunkType1_14;
import com.viaversion.viaversion.api.type.types.chunk.ChunkType1_15;
import com.viaversion.viaversion.api.type.types.chunk.ChunkType26_1;
import com.viaversion.viaversion.common.PlatformTestBase;
import com.viaversion.viaversion.configuration.AbstractViaConfig;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v1_14_3to1_14_4.packet.ClientboundPackets1_14_4;
import com.viaversion.viaversion.protocols.v1_14_4to1_15.Protocol1_14_4To1_15;
import com.viaversion.viaversion.protocols.v26_3to26_4.Protocol26_3To26_4;
import com.viaversion.viaversion.util.MathUtil;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Biomes of servers older than 1.15 keep their block columns for 26.4 clients. The 1.15 conversion passes the columns through
 * in the first 256 entries of the biome array for 26.4 clients, and 26.4 spreads them over every section.
 */
class BiomeColumns26_4Test extends PlatformTestBase {

    // The height of every world on servers before 1.15
    private static final int SECTIONS = 16;
    private static final int BIOMES = 40;

    @Test
    void test1_15ConversionKeepsColumnsFor26_4Clients() throws Exception {
        final int[] columns = columns(0);
        final int[] converted = convert1_15(connection(ProtocolVersion.v1_8), 3, -7, columns);
        Assertions.assertArrayEquals(columns, Arrays.copyOf(converted, 256));

        // Unchanged output for older clients, the middle column of each cell
        final Protocol26_4Test.TestConnection oldClient = connection(ProtocolVersion.v1_8);
        oldClient.getProtocolInfo().setProtocolVersion(ProtocolVersion.v26_3);
        final int[] cells = convert1_15(oldClient, 3, -7, columns);
        for (int i = 0; i < cells.length; i++) {
            Assertions.assertEquals(middle(columns, i & 3, i >> 2 & 3), cells[i], "at " + i);
        }
    }

    @Test
    void testColumnsInBothModes() throws Exception {
        for (final boolean emulate : new boolean[]{true, false}) {
            setEmulate26_3BiomeZoom(emulate);
            try {
                final int[] columns = columns(0);
                final Protocol26_4Test.TestConnection connection = connection(ProtocolVersion.v1_8);
                final Chunk chunk = convert26_4(connection, chunk(3, -7, convert1_15(connection, 3, -7, columns)));

                final Set<DataPalette> palettes = Collections.newSetFromMap(new IdentityHashMap<>());
                for (final ChunkSection section : chunk.getSections()) {
                    Assertions.assertTrue(palettes.add(section.palette(PaletteType.BIOMES)), "shared palette");
                }
                assertColumns(chunk, columns);
            } finally {
                setEmulate26_3BiomeZoom(true);
            }
        }
    }

    @Test
    void testHeldBackChunks() throws Exception {
        // Chunks can pass the 1.15 conversion well before getting to 26.4, the same one even more than once
        final Protocol26_4Test.TestConnection connection = connection(ProtocolVersion.v1_12_2);
        final int[] first = columns(0);
        final int[] other = columns(1);
        final int[] second = columns(2);
        final ByteBuf firstChunk = chunk(0, 0, convert1_15(connection, 0, 0, first));
        final ByteBuf otherChunk = chunk(1, 0, convert1_15(connection, 1, 0, other));
        final ByteBuf secondChunk = chunk(0, 0, convert1_15(connection, 0, 0, second));
        assertColumns(convert26_4(connection, firstChunk), first);
        assertColumns(convert26_4(connection, otherChunk), other);
        assertColumns(convert26_4(connection, secondChunk), second);
    }

    @Test
    void testColumnsOfDroppedPacketsAreSkipped() throws Exception {
        setEmulate26_3BiomeZoom(false);
        try {
            final Protocol26_4Test.TestConnection connection = connection(ProtocolVersion.v1_8);
            convert1_15(connection, 0, 0, columns(0));
            final int[] columns = columns(1);
            assertColumns(convert26_4(connection, chunk(0, 0, convert1_15(connection, 0, 0, columns))), columns);
        } finally {
            setEmulate26_3BiomeZoom(true);
        }
    }

    @Test
    void testUniformColumns() throws Exception {
        final int[] columns = new int[256];
        Arrays.fill(columns, 7);
        final Protocol26_4Test.TestConnection connection = connection(ProtocolVersion.v1_12_2);
        for (final ChunkSection section : convert26_4(connection, chunk(0, 0, convert1_15(connection, 0, 0, columns))).getSections()) {
            final DataPalette biomes = section.palette(PaletteType.BIOMES);
            Assertions.assertEquals(1, biomes.size());
            Assertions.assertEquals(7, biomes.idByIndex(0));
        }
    }

    @Test
    void testInvalidBiome() throws Exception {
        // Biome -1 becomes 0, as when converting to 1.18. ChunkType1_14 cannot write -1, so it is put in the 1.15 output, which is a plain copy of the columns
        final Protocol26_4Test.TestConnection connection = connection(ProtocolVersion.v1_8);
        final int[] biomeData = convert1_15(connection, 0, 0, columns(0));
        biomeData[5 << 4 | 9] = -1;
        biomeData[6 << 4 | 6] = -1;
        final int[] expected = columns(0);
        expected[5 << 4 | 9] = 0;
        expected[6 << 4 | 6] = 0;
        assertColumns(convert26_4(connection, chunk(0, 0, biomeData)), expected);
    }

    @Test
    void testNotUsedFor1_15Servers() throws Exception {
        setEmulate26_3BiomeZoom(false);
        try {
            final int[] columns = columns(0);
            final Protocol26_4Test.TestConnection connection = connection(ProtocolVersion.v1_15);
            final int[] cells = new int[1024];
            for (int i = 0; i < cells.length; i++) {
                cells[i] = middle(columns, i & 3, i >> 2 & 3);
            }
            assertCells(convert26_4(connection, chunk(1, 2, cells)), columns);
        } finally {
            setEmulate26_3BiomeZoom(true);
        }
    }

    private static void assertColumns(final Chunk chunk, final int[] columns) {
        Assertions.assertEquals(SECTIONS, chunk.getSections().length);
        for (final ChunkSection section : chunk.getSections()) {
            final DataPalette biomes = section.palette(PaletteType.BIOMES);
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        Assertions.assertEquals(columns[z << 4 | x], biomes.idAt(biomes.index(x, y, z)), "at " + x + " " + y + " " + z);
                    }
                }
            }
        }
    }

    /**
     * Asserts the blocky expansion of the cells, the biome of the middle column of each.
     */
    private static void assertCells(final Chunk chunk, final int[] columns) {
        for (final ChunkSection section : chunk.getSections()) {
            final DataPalette biomes = section.palette(PaletteType.BIOMES);
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        Assertions.assertEquals(middle(columns, x >> 2, z >> 2), biomes.idAt(biomes.index(x, y, z)));
                    }
                }
            }
        }
    }

    private static int middle(final int[] columns, final int cellX, final int cellZ) {
        return columns[(cellZ << 2 | 2) << 4 | cellX << 2 | 2];
    }

    /**
     * Biome columns that differ inside every cell, the edge columns and the middle ones by variant.
     */
    private static int[] columns(final int variant) {
        final int[] columns = new int[256];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                columns[z << 4 | x] = (x * 7 + z * 3) % 5 + (x > 12 ? 20 : 1) + ((x & 3) == 2 && (z & 3) == 2 ? variant * 5 : 0);
            }
        }
        return columns;
    }

    private static Protocol26_4Test.TestConnection connection(final ProtocolVersion serverVersion) {
        final Protocol26_4Test.TestConnection connection = Protocol26_4Test.connection(serverVersion);
        final EntityTracker tracker = Protocol26_4Test.protocol().getEntityRewriter().tracker(connection);
        tracker.setCurrentWorldSectionHeight(SECTIONS);
        tracker.setCurrentMinY(0);
        tracker.setBiomesSent(BIOMES);
        return connection;
    }

    /**
     * Sends a 1.14 chunk with the given biome columns through the 1.15 conversion and returns the 1024 biomes it made.
     */
    private static int[] convert1_15(final Protocol26_4Test.TestConnection connection, final int chunkX, final int chunkZ, final int[] columns) throws Exception {
        final ByteBuf in = Unpooled.buffer();
        final Chunk chunk = new BaseChunk(chunkX, chunkZ, true, false, 0, new ChunkSection[16], columns.clone(), new CompoundTag(), new ArrayList<>());
        ChunkType1_14.TYPE.write(in, chunk);
        final PacketWrapperImpl wrapper = new PacketWrapperImpl(ClientboundPackets1_14_4.LEVEL_CHUNK.getId(), in, connection);
        Via.getManager().getProtocolManager().getProtocol(Protocol1_14_4To1_15.class).transform(Direction.CLIENTBOUND, State.PLAY, wrapper);
        final int[] biomes = wrapper.get(ChunkType1_15.TYPE, 0).getBiomeData();
        Assertions.assertEquals(1024, biomes.length);
        return biomes;
    }

    /**
     * A 26.3 chunk with the 1024 biomes of 1.15 split into sections of 64, -1 replaced by 0, as the 1.18 conversion does.
     */
    private static ByteBuf chunk(final int chunkX, final int chunkZ, final int[] biomeData) {
        final ChunkSection[] sections = new ChunkSection[SECTIONS];
        for (int i = 0; i < SECTIONS; i++) {
            final ChunkSectionImpl section = new ChunkSectionImpl(false);
            section.palette(PaletteType.BLOCKS).addId(0);
            final DataPaletteImpl cells = new DataPaletteImpl(ChunkSection.BIOME_SIZE);
            for (int j = 0; j < ChunkSection.BIOME_SIZE; j++) {
                final int biome = biomeData[i * ChunkSection.BIOME_SIZE + j];
                cells.setIdAt(j, biome != -1 ? biome : 0);
            }
            section.addPalette(PaletteType.BIOMES, cells);
            sections[i] = section;
        }

        final ByteBuf buf = Unpooled.buffer();
        final Protocol26_3To26_4 protocol = Protocol26_4Test.protocol();
        new ChunkType26_1(SECTIONS, MathUtil.ceilLog2(protocol.getMappingData().getBlockStateMappings().size()), MathUtil.ceilLog2(BIOMES))
            .write(buf, new Chunk1_21_5(chunkX, chunkZ, sections, new Heightmap[0], new ArrayList<>()));
        return buf;
    }

    private static Chunk convert26_4(final Protocol26_4Test.TestConnection connection, final ByteBuf chunk) throws Exception {
        final PacketWrapperImpl wrapper = new PacketWrapperImpl(0, chunk, connection);
        return Protocol26_4Test.protocol().getBlockRewriter().handleChunk1_18(wrapper);
    }

    private static void setEmulate26_3BiomeZoom(final boolean emulate) throws Exception {
        final Field field = AbstractViaConfig.class.getDeclaredField("emulate26_3BiomeZoom");
        field.setAccessible(true);
        field.set(Via.getConfig(), emulate);
    }
}
