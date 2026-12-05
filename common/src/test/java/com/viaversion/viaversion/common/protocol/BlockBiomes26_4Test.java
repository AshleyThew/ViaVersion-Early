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

import com.viaversion.viaversion.api.minecraft.chunks.ChunkSection;
import com.viaversion.viaversion.api.minecraft.chunks.DataPalette;
import com.viaversion.viaversion.api.minecraft.chunks.DataPaletteImpl;
import com.viaversion.viaversion.protocols.v26_3to26_4.data.BlockBiomes26_4;
import java.util.Arrays;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Compares the biomes resolved for every block of a chunk to what the vanilla biome lookup returns for the same cells.
 */
class BlockBiomes26_4Test {

    private static final int MIN_SECTION = -4;
    private static final int SECTIONS = 3;
    private static final int CHUNK_X = 5;
    private static final int CHUNK_Z = -3;
    private static final long SEED = 0x1234_5678_9ABC_DEFL;
    private static final int CENTER = 4;

    @Test
    void testAgainstVanilla() {
        final int[] biomes = blockBiomes(chunks(true));
        final int[] counts = new int[5];
        for (final int biome : biomes) {
            counts[biome]++;
        }

        Assertions.assertArrayEquals(new int[]{0, 3, 1, 1, 3, 3, 3, 3, 3, 3, 4, 4, 4, 4, 4, 4}, Arrays.copyOf(biomes, 16));
        Assertions.assertArrayEquals(new int[]{2564, 2394, 2545, 2490, 2295}, counts);
        Assertions.assertEquals(-1379425121, Arrays.hashCode(biomes));
    }

    @Test
    void testUnknownNeighbours() {
        // Only the outer two rows of blocks can take their biome from another chunk
        final int[] expected = blockBiomes(chunks(true));
        final int[] biomes = blockBiomes(chunks(false));
        for (int section = 0; section < SECTIONS; section++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 2; z < 14; z++) {
                    for (int x = 2; x < 14; x++) {
                        final int index = section * ChunkSection.SIZE + (y << 8 | z << 4 | x);
                        Assertions.assertEquals(expected[index], biomes[index], "biome at " + x + ", " + y + ", " + z + " of section " + section);
                    }
                }
            }
        }
    }

    @Test
    void testSingleBiome() {
        final DataPalette[][] chunks = new DataPalette[9][];
        chunks[CENTER] = new DataPalette[SECTIONS];
        for (int section = 0; section < SECTIONS; section++) {
            final DataPaletteImpl cells = new DataPaletteImpl(ChunkSection.BIOME_SIZE, 1);
            cells.addId(7);
            chunks[CENTER][section] = cells;
        }

        for (final DataPalette palette : BlockBiomes26_4.toBlockBiomes(chunks, CHUNK_X, CHUNK_Z, MIN_SECTION, SEED)) {
            Assertions.assertEquals(1, palette.size());
            Assertions.assertEquals(7, palette.idAt(0));
        }
    }

    private static int[] blockBiomes(final DataPalette[][] chunks) {
        final DataPalette[] palettes = BlockBiomes26_4.toBlockBiomes(chunks, CHUNK_X, CHUNK_Z, MIN_SECTION, SEED);
        final int[] biomes = new int[SECTIONS * ChunkSection.SIZE];
        for (int section = 0; section < SECTIONS; section++) {
            for (int i = 0; i < ChunkSection.SIZE; i++) {
                biomes[section * ChunkSection.SIZE + i] = palettes[section].idAt(i);
            }
        }
        return biomes;
    }

    private static DataPalette[][] chunks(final boolean neighbours) {
        final DataPalette[][] chunks = new DataPalette[9][];
        for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
            for (int offsetX = -1; offsetX <= 1; offsetX++) {
                if (!neighbours && (offsetX != 0 || offsetZ != 0)) {
                    continue;
                }

                final DataPalette[] sections = new DataPalette[SECTIONS];
                for (int section = 0; section < SECTIONS; section++) {
                    final DataPaletteImpl cells = new DataPaletteImpl(ChunkSection.BIOME_SIZE);
                    for (int y = 0; y < 4; y++) {
                        for (int z = 0; z < 4; z++) {
                            for (int x = 0; x < 4; x++) {
                                cells.setIdAt(y << 4 | z << 2 | x, cell(
                                    ((CHUNK_X + offsetX) << 2) + x,
                                    ((MIN_SECTION + section) << 2) + y,
                                    ((CHUNK_Z + offsetZ) << 2) + z
                                ));
                            }
                        }
                    }
                    sections[section] = cells;
                }
                chunks[(offsetZ + 1) * 3 + offsetX + 1] = sections;
            }
        }
        return chunks;
    }

    // Biome of a cell by its position in the world
    private static int cell(final int x, final int y, final int z) {
        return Math.floorMod(x * 7 + y * 13 + z * 3 + (x * z >> 1), 5);
    }
}
