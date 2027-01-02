/*
 * This file is part of ViaVersion - https://github.com/ViaVersion/ViaVersion
 * Copyright (C) 2016-2027 ViaVersion and contributors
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
import com.viaversion.viaversion.api.protocol.packet.Direction;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.common.PlatformTestBase;
import com.viaversion.viaversion.connection.UserConnectionImpl;
import com.viaversion.viaversion.protocol.ProtocolPipelineImpl;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v1_16_1to1_16_2.packet.ClientboundPackets1_16_2;
import com.viaversion.viaversion.protocols.v1_16_4to1_17.Protocol1_16_4To1_17;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Servers from 1.9 to 1.16 teleport riding players before they dismount them, so 1.21.2+ clients have to be told to dismount.
 */
class TeleportDismount1_17Test extends PlatformTestBase {

    private static final byte RELATIVE_X = 1;

    @Test
    void testDismountsNewClientsOnly() {
        for (final ProtocolVersion server : new ProtocolVersion[]{ProtocolVersion.v1_9, ProtocolVersion.v1_12_2, ProtocolVersion.v1_16_4}) {
            Assertions.assertTrue(dismounts(connection(ProtocolVersion.v1_21_2, server), 1, 0));
            Assertions.assertTrue(dismounts(connection(ProtocolVersion.v26_4, server), 1, 0));
            Assertions.assertFalse(dismounts(connection(ProtocolVersion.v1_21, server), 1, 0));
            Assertions.assertFalse(dismounts(connection(ProtocolVersion.v1_17, server), 1, 0));
        }
    }

    @Test
    void testKeepsPlayersMountedOn1_8() {
        // 1.8 teleports players right after mounting, and sends the dismount before the teleport
        Assertions.assertFalse(dismounts(connection(ProtocolVersion.v26_4, ProtocolVersion.v1_8), 1, 0));
    }

    @Test
    void testRepeatedTeleportKeepsPlayerMounted() {
        final UserConnectionImpl connection = connection(ProtocolVersion.v26_4, ProtocolVersion.v1_16_4);
        Assertions.assertTrue(dismounts(connection, 1, 0));
        Assertions.assertFalse(dismounts(connection, 1, 0));
        Assertions.assertFalse(dismounts(connection, 1, 0));
        Assertions.assertTrue(dismounts(connection, 2, 0));
        Assertions.assertTrue(dismounts(connection, 1, 0));

        // The same offset again is a new teleport
        Assertions.assertTrue(dismounts(connection, 1, RELATIVE_X));
        Assertions.assertTrue(dismounts(connection, 1, RELATIVE_X));
        Assertions.assertTrue(dismounts(connection, 1, 0));
    }

    private static UserConnectionImpl connection(final ProtocolVersion client, final ProtocolVersion server) {
        final UserConnectionImpl connection = new UserConnectionImpl(new EmbeddedChannel(new ChannelInboundHandlerAdapter()));
        connection.getProtocolInfo().setProtocolVersion(client);
        connection.getProtocolInfo().setServerProtocolVersion(server);
        connection.getProtocolInfo().setState(State.PLAY);
        new ProtocolPipelineImpl(connection).add(Via.getManager().getProtocolManager().getProtocol(Protocol1_16_4To1_17.class));
        return connection;
    }

    private static boolean dismounts(final UserConnectionImpl connection, final double x, final int relativeArguments) {
        final ByteBuf in = Unpooled.buffer();
        in.writeDouble(x);
        in.writeDouble(64);
        in.writeDouble(1);
        in.writeFloat(0); // Yaw
        in.writeFloat(0); // Pitch
        in.writeByte(relativeArguments);
        Types.VAR_INT.writePrimitive(in, 1); // Teleport id

        final PacketWrapperImpl wrapper = new PacketWrapperImpl(ClientboundPackets1_16_2.PLAYER_POSITION.getId(), in, connection);
        try {
            Via.getManager().getProtocolManager().getProtocol(Protocol1_16_4To1_17.class).transform(Direction.CLIENTBOUND, State.PLAY, wrapper);
        } catch (final Exception e) {
            throw new AssertionError(e);
        }
        return wrapper.get(Types.BOOLEAN, 0);
    }
}
