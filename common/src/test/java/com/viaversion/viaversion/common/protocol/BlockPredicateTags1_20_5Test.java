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
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.DataItem;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.data.AdventureModePredicate;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.common.PlatformTestBase;
import com.viaversion.viaversion.connection.UserConnectionImpl;
import com.viaversion.viaversion.protocol.ProtocolPipelineImpl;
import com.viaversion.viaversion.protocols.v1_20_2to1_20_3.packet.ClientboundPackets1_20_3;
import com.viaversion.viaversion.protocols.v1_20_3to1_20_5.Protocol1_20_3To1_20_5;
import com.viaversion.viaversion.protocols.v1_20_3to1_20_5.storage.BlockTags;
import com.viaversion.viaversion.protocols.v1_20_3to1_20_5.storage.ProtocolStorables1_20_5;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Block tags in CanPlaceOn/CanDestroy are sent as the tag's blocks: 1.20.5+ clients resolve tags while decoding an item,
 * before they have applied tags that pre-1.20.2 servers only send in the play state.
 */
public class BlockPredicateTags1_20_5Test extends PlatformTestBase {

    private Protocol1_20_3To1_20_5 protocol;
    private UserConnectionImpl connection;

    @BeforeEach
    void setUp() {
        protocol = Via.getManager().getProtocolManager().getProtocol(Protocol1_20_3To1_20_5.class);
        connection = new UserConnectionImpl(new EmbeddedChannel(new ChannelInboundHandlerAdapter()));
        connection.getProtocolInfo().setProtocolVersion(ProtocolVersion.v1_20_5);
        connection.getProtocolInfo().setServerProtocolVersion(ProtocolVersion.v1_20_3);
        new ProtocolPipelineImpl(connection).add(protocol);

        // Server tags: block tag test:place with stone (1) and granite (2), and an item tag of the same name
        final PacketWrapper tags = PacketWrapper.create(ClientboundPackets1_20_3.UPDATE_TAGS, connection);
        tags.write(Types.VAR_INT, 2);
        tags.write(Types.STRING, "minecraft:item");
        tags.write(Types.VAR_INT, 1);
        tags.write(Types.STRING, "test:items");
        tags.write(Types.VAR_INT_ARRAY_PRIMITIVE, new int[]{1});
        tags.write(Types.STRING, "minecraft:block");
        tags.write(Types.VAR_INT, 1);
        tags.write(Types.STRING, "test:place");
        tags.write(Types.VAR_INT_ARRAY_PRIMITIVE, new int[]{1, 2});
        tags.resetReader();
        ((ProtocolStorables1_20_5) connection.storables(protocol)).setBlockTags(new BlockTags(tags));
    }

    @Test
    void testBlockTagIsSentAsItsBlocks() {
        final AdventureModePredicate canPlaceOn = toClient("#test:place").dataContainer().get(StructuredDataKey.CAN_PLACE_ON1_20_5);
        Assertions.assertNotNull(canPlaceOn);
        Assertions.assertEquals(1, canPlaceOn.predicates().length);
        Assertions.assertFalse(canPlaceOn.predicates()[0].holderSet().hasTagKey());
        Assertions.assertArrayEquals(new int[]{1, 2}, canPlaceOn.predicates()[0].holderSet().ids());
    }

    @Test
    void testUnknownTagsAreDropped() {
        final AdventureModePredicate canPlaceOn = toClient("#test:items", "#test:missing", "minecraft:stone").dataContainer().get(StructuredDataKey.CAN_PLACE_ON1_20_5);
        Assertions.assertEquals(1, canPlaceOn.predicates().length);
        Assertions.assertArrayEquals(new int[]{1}, canPlaceOn.predicates()[0].holderSet().ids());
    }

    @Test
    void testOriginalTagIsRestoredToServer() {
        final Item serverItem = protocol.getItemRewriter().handleItemToServer(connection, toClient("#test:place"));
        final ListTag<StringTag> canPlaceOn = serverItem.tag().getListTag("CanPlaceOn", StringTag.class);
        Assertions.assertEquals(1, canPlaceOn.size());
        Assertions.assertEquals("#test:place", canPlaceOn.get(0).getValue());
    }

    private Item toClient(final String... predicates) {
        final ListTag<StringTag> canPlaceOn = new ListTag<>(StringTag.class);
        for (final String predicate : predicates) {
            canPlaceOn.add(new StringTag(predicate));
        }
        final CompoundTag tag = new CompoundTag();
        tag.put("CanPlaceOn", canPlaceOn);
        return protocol.getItemRewriter().handleItemToClient(connection, new DataItem(1, (byte) 1, tag));
    }
}
