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

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.Holder;
import com.viaversion.viaversion.api.minecraft.SoundEvent;
import com.viaversion.viaversion.api.protocol.packet.Direction;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.common.PlatformTestBase;
import com.viaversion.viaversion.connection.UserConnectionImpl;
import com.viaversion.viaversion.exception.CancelException;
import com.viaversion.viaversion.protocol.ProtocolPipelineImpl;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_3to26_4.Protocol26_3To26_4;
import com.viaversion.viaversion.protocols.v26_3to26_4.packet.ClientboundPackets26_4;
import com.viaversion.viaversion.util.Key;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Runs packets through the 26.3 to 26.4 protocol and checks what comes out.
 */
class Protocol26_4Test extends PlatformTestBase {

    private static final BlockPosition POSITION = new BlockPosition(10, 64, -5);

    @Test
    void testLevelEventBlockStates() {
        final Protocol26_3To26_4 protocol = protocol();
        final int blockState = changedBlockState();
        final int mappedBlockState = protocol.getMappingData().getNewBlockStateId(blockState);
        for (final int event : new int[]{2001, 2014, 3008}) {
            final ByteBuf out = transform(connection(), Direction.CLIENTBOUND, ClientboundPackets26_3.LEVEL_EVENT, levelEvent(event, blockState));
            Assertions.assertNotNull(out);
            Assertions.assertEquals(ClientboundPackets26_4.LEVEL_EVENT.getId(), Types.VAR_INT.readPrimitive(out));
            Assertions.assertEquals(event, out.readInt());
            Assertions.assertEquals(POSITION, Types.BLOCK_POSITION1_14.read(out));
            Assertions.assertEquals(mappedBlockState, out.readInt(), "block state of level event " + event);
            Assertions.assertFalse(out.readBoolean());
        }

        // Other data is left alone
        final ByteBuf out = transform(connection(), Direction.CLIENTBOUND, ClientboundPackets26_3.LEVEL_EVENT, levelEvent(2000, blockState));
        Assertions.assertNotNull(out);
        Types.VAR_INT.readPrimitive(out);
        out.readInt();
        Types.BLOCK_POSITION1_14.read(out);
        Assertions.assertEquals(blockState, out.readInt());
    }

    @Test
    void testRemovedLevelEventsBecomeSounds() {
        assertLevelEventSound(1002, 0, "block.dispenser.launch", 4, 1F, 1.2F, 1.2F);
        assertLevelEventSound(1004, 0, "entity.firework_rocket.shoot", 6, 1F, 1.2F, 1.2F);
        assertLevelEventSound(1009, 1, "entity.generic.extinguish_fire", 4, 0.7F, 1.2F, 2F);
        assertLevelEventSound(1051, 0, "entity.wind_charge.throw", 4, 0.5F, 0.4F / 1.2F, 0.4F / 0.8F);

        // Still a level event
        final ByteBuf out = transform(connection(), Direction.CLIENTBOUND, ClientboundPackets26_3.LEVEL_EVENT, levelEvent(1009, 0));
        Assertions.assertNotNull(out);
        Assertions.assertEquals(ClientboundPackets26_4.LEVEL_EVENT.getId(), Types.VAR_INT.readPrimitive(out));
        Assertions.assertEquals(1009, out.readInt());
    }

    private static void assertLevelEventSound(final int event, final int data, final String sound, final int source, final float volume, final float minPitch, final float maxPitch) {
        final ByteBuf out = transform(connection(), Direction.CLIENTBOUND, ClientboundPackets26_3.LEVEL_EVENT, levelEvent(event, data));
        Assertions.assertNotNull(out);
        Assertions.assertEquals(ClientboundPackets26_4.SOUND.getId(), Types.VAR_INT.readPrimitive(out), "packet of level event " + event);
        final Holder<SoundEvent> holder = Types.SOUND_EVENT.read(out);
        Assertions.assertTrue(holder.hasId());
        Assertions.assertEquals(sound, Key.stripMinecraftNamespace(protocol().getMappingData().getFullSoundMappings().mappedIdentifier(holder.id())));
        Assertions.assertEquals(source, Types.VAR_INT.readPrimitive(out));
        Assertions.assertEquals(POSITION.x() * 8 + 4, out.readInt());
        Assertions.assertEquals(POSITION.y() * 8 + 4, out.readInt());
        Assertions.assertEquals(POSITION.z() * 8 + 4, out.readInt());
        Assertions.assertEquals(volume, out.readFloat());
        final float pitch = out.readFloat();
        Assertions.assertTrue(pitch >= minPitch && pitch <= maxPitch, "pitch " + pitch);
        out.readLong(); // Seed
        Assertions.assertEquals(0, out.readableBytes());
    }

    private static int changedBlockState() {
        final Protocol26_3To26_4 protocol = protocol();
        for (int id = 0; ; id++) {
            if (protocol.getMappingData().getNewBlockStateId(id) != id) {
                return id;
            }
        }
    }

    static Consumer<ByteBuf> levelEvent(final int event, final int data) {
        return buf -> {
            buf.writeInt(event);
            Types.BLOCK_POSITION1_14.write(buf, POSITION);
            buf.writeInt(data);
            buf.writeBoolean(false); // Global
        };
    }

    static Protocol26_3To26_4 protocol() {
        return Via.getManager().getProtocolManager().getProtocol(Protocol26_3To26_4.class);
    }

    static TestConnection connection() {
        final TestConnection connection = new TestConnection();
        connection.getProtocolInfo().setProtocolVersion(ProtocolVersion.v26_4);
        connection.getProtocolInfo().setServerProtocolVersion(ProtocolVersion.v26_3);
        connection.getProtocolInfo().setState(State.PLAY);
        new ProtocolPipelineImpl(connection).add(protocol());
        return connection;
    }

    /**
     * Transforms a packet with this protocol.
     *
     * @return the transformed packet with its id, or null if it was cancelled
     */
    static @Nullable ByteBuf transform(final TestConnection connection, final Direction direction, final PacketType type, final Consumer<ByteBuf> writer) {
        return transform(connection, direction, type.state(), type.getId(), writer);
    }

    static @Nullable ByteBuf transform(final TestConnection connection, final Direction direction, final State state, final int id, final Consumer<ByteBuf> writer) {
        final ByteBuf in = Unpooled.buffer();
        writer.accept(in);
        final PacketWrapperImpl wrapper = new PacketWrapperImpl(id, in, connection);
        try {
            protocol().transform(direction, state, wrapper);
        } catch (final CancelException e) {
            return null;
        } catch (final Exception e) {
            throw new AssertionError(e);
        }
        if (wrapper.isCancelled()) {
            return null;
        }

        final ByteBuf out = Unpooled.buffer();
        try {
            wrapper.writeToBuffer(out);
        } catch (final Exception e) {
            throw new AssertionError(e);
        }
        return out;
    }

    static final class TestConnection extends UserConnectionImpl {

        final List<ByteBuf> sentToServer = new ArrayList<>();
        final List<ByteBuf> sentToClient = new ArrayList<>();

        TestConnection() {
            super(new EmbeddedChannel(new ChannelInboundHandlerAdapter()));
        }

        @Override
        public void sendRawPacketToServer(final ByteBuf packet) {
            sentToServer.add(packet);
        }

        @Override
        public void scheduleSendRawPacketToServer(final ByteBuf packet) {
            sentToServer.add(packet);
        }

        @Override
        public void sendRawPacket(final ByteBuf packet) {
            sentToClient.add(packet);
        }

        @Override
        public void scheduleSendRawPacket(final ByteBuf packet) {
            sentToClient.add(packet);
        }
    }
}
