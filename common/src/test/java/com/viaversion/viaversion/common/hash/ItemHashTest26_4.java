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
package com.viaversion.viaversion.common.hash;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.minecraft.Holder;
import com.viaversion.viaversion.api.minecraft.codec.CodecContext;
import com.viaversion.viaversion.api.minecraft.item.data.Equippable;
import com.viaversion.viaversion.api.minecraft.item.data.TooltipDisplay;
import com.viaversion.viaversion.api.minecraft.item.data.consumable.Consumable1_21_2;
import com.viaversion.viaversion.api.minecraft.item.data.consumable.ConsumeEffect;
import com.viaversion.viaversion.api.protocol.Protocol;
import com.viaversion.viaversion.codec.CodecRegistryContext;
import com.viaversion.viaversion.codec.hash.HashFunction;
import com.viaversion.viaversion.codec.hash.HashOps;
import com.viaversion.viaversion.common.PlatformTestBase;
import com.viaversion.viaversion.connection.UserConnectionImpl;
import com.viaversion.viaversion.protocols.v26_3to26_4.Protocol26_3To26_4;
import it.unimi.dsi.fastutil.ints.IntLinkedOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSortedSet;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Hashes of the item components that changed their format in 26.4, compared to what the vanilla client calculates.
 */
public class ItemHashTest26_4 extends PlatformTestBase {

    // Ids of the 26.4 registries
    private static final int GENERIC_DRINK_SOUND = 499;
    private static final int GENERIC_EAT_SOUND = 500;
    private static final int ARMOR_EQUIP_GENERIC_SOUND = 50;
    private static final int ARMOR_EQUIP_IRON_SOUND = 52;
    private static final int SHEARS_SNIP_SOUND = 999;
    private static final int ENCHANTMENTS_COMPONENT = 13;
    private static final int ATTRIBUTE_MODIFIERS_COMPONENT = 16;
    private static final int HEAD_SLOT = 4;
    private static final int EAT_ANIMATION = 1;
    private static final int DRINK_ANIMATION = 2;
    private static HashOps hasher;

    @BeforeAll
    static void loadContext() {
        final UserConnectionImpl dummyConnection = new UserConnectionImpl(null);
        final Protocol<?, ?, ?, ?> protocol = Via.getManager().getProtocolManager().getProtocol(Protocol26_3To26_4.class);
        protocol.init(dummyConnection);
        final CodecRegistryContext context = new CodecRegistryContext(protocol, CodecContext.RegistryAccess.of(protocol, dummyConnection), true);
        hasher = new HashOps(context, HashFunction.crc32c());
    }

    @BeforeEach
    void resetHasher() {
        hasher.reset();
    }

    @Test
    void testConsumableWithSound() {
        hasher.write(Consumable1_21_2.TYPE26_4, new Consumable1_21_2(2F, DRINK_ANIMATION, Holder.of(GENERIC_DRINK_SOUND), false, new ConsumeEffect<?>[0]));
        Assertions.assertEquals(1795894499, hasher.hash(), "consumable hash mismatch");
    }

    @Test
    void testConsumableWithFormerDefaultSound() {
        // The eating sound is no longer left out
        hasher.write(Consumable1_21_2.TYPE26_4, new Consumable1_21_2(1.6F, EAT_ANIMATION, Holder.of(GENERIC_EAT_SOUND), true, new ConsumeEffect<?>[0]));
        Assertions.assertEquals(-1537764575, hasher.hash(), "consumable hash mismatch");
    }

    @Test
    void testConsumableWithoutSound() {
        hasher.write(Consumable1_21_2.TYPE26_4, new Consumable1_21_2(1.6F, EAT_ANIMATION, null, true, new ConsumeEffect<?>[0]));
        Assertions.assertEquals(-982207288, hasher.hash(), "consumable hash mismatch");
    }

    @Test
    void testEquippableWithSounds() {
        hasher.write(Equippable.TYPE26_4, new Equippable(HEAD_SLOT, Holder.of(ARMOR_EQUIP_IRON_SOUND), null, null, null, true, true, true, false, true, Holder.of(SHEARS_SNIP_SOUND)));
        Assertions.assertEquals(599359894, hasher.hash(), "equippable hash mismatch");
    }

    @Test
    void testEquippableWithFormerDefaultSounds() {
        hasher.write(Equippable.TYPE26_4, new Equippable(HEAD_SLOT, Holder.of(ARMOR_EQUIP_GENERIC_SOUND), null, null, null, true, true, true, false, false, Holder.of(SHEARS_SNIP_SOUND)));
        Assertions.assertEquals(1088613008, hasher.hash(), "equippable hash mismatch");
    }

    @Test
    void testEquippableWithoutSounds() {
        hasher.write(Equippable.TYPE26_4, new Equippable(HEAD_SLOT, null, null, null, null, true, true, true, false, false, null));
        Assertions.assertEquals(497790992, hasher.hash(), "equippable hash mismatch");
    }

    @Test
    void testTooltipDisplay() {
        hasher.write(TooltipDisplay.TYPE26_4, new TooltipDisplay(true, false, new IntLinkedOpenHashSet()));
        Assertions.assertEquals(-982207288, hasher.hash(), "tooltip_display hash mismatch");
    }

    @Test
    void testTooltipDisplayWithoutSplitLines() {
        hasher.write(TooltipDisplay.TYPE26_4, new TooltipDisplay(false, false, new IntLinkedOpenHashSet()));
        Assertions.assertEquals(198929634, hasher.hash(), "tooltip_display hash mismatch");
    }

    @Test
    void testTooltipDisplayWithHiddenComponents() {
        final IntSortedSet hiddenComponents = new IntLinkedOpenHashSet();
        hiddenComponents.add(ENCHANTMENTS_COMPONENT);
        hiddenComponents.add(ATTRIBUTE_MODIFIERS_COMPONENT);
        hasher.write(TooltipDisplay.TYPE26_4, new TooltipDisplay(true, true, hiddenComponents));
        Assertions.assertEquals(1819877385, hasher.hash(), "tooltip_display hash mismatch");
    }
}
