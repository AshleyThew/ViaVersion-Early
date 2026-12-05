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

import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPacket26_3;
import com.viaversion.viaversion.protocols.v26_3to26_4.Protocol26_3To26_4;
import com.viaversion.viaversion.rewriter.CommandRewriter;
import com.viaversion.viaversion.util.Key;
import java.util.Set;

/**
 * Arguments and suggestion providers are serialized through registries as of 26.4.
 */
public final class CommandRewriter26_4 extends CommandRewriter<ClientboundPacket26_3> {

    private static final String[] STRING_ARGUMENT_TYPES = {"word", "quoted_string", "greedy_string"};
    private static final String[] SUGGESTION_TYPES = {"ask_server", "available_sounds", "summonable_entities", "post_effects"};
    private static final Set<String> CENTERED_POSITION_ARGUMENT_TYPES = Set.of("vec2", "vec3");
    private static final Set<String> CONTEXT_ARGUMENT_TYPES = Set.of(
        "loot_table", "loot_predicate", "loot_modifier", "context_float_provider", "context_int_provider", "slot_source"
    );
    // Has every context parameter, older servers don't tell which ones an argument may use
    private static final int GENERIC_CONTEXT_KEY_SET = 1;
    private static final byte ARGUMENT_NODE = 2;
    private static final byte REDIRECT_FLAG = 0x08;
    private static final byte CUSTOM_SUGGESTIONS_FLAG = 0x10;

    public CommandRewriter26_4(final Protocol26_3To26_4 protocol) {
        super(protocol);
    }

    @Override
    public void handle1_19(final PacketWrapper wrapper) {
        final int size = wrapper.passthrough(Types.VAR_INT);
        for (int i = 0; i < size; i++) {
            final byte flags = wrapper.passthrough(Types.BYTE);
            wrapper.passthrough(Types.VAR_INT_ARRAY_PRIMITIVE); // Children indices
            if ((flags & REDIRECT_FLAG) != 0) {
                wrapper.passthrough(Types.VAR_INT); // Redirect node index
            }

            final byte nodeType = (byte) (flags & 0x03);
            if (nodeType == 0) {
                continue;
            }

            wrapper.passthrough(Types.STRING); // Name
            if (nodeType != ARGUMENT_NODE) {
                continue;
            }

            final int argumentTypeId = wrapper.read(Types.VAR_INT);
            final String namespacedArgumentType = argumentType(argumentTypeId);
            if (namespacedArgumentType == null) {
                // Unknown argument types fail the registry lookup of the client now, they can only be replaced
                wrapper.write(Types.VAR_INT, mappedArgumentTypeId("greedy_string"));
            } else {
                handleArgument(wrapper, namespacedArgumentType, Key.stripMinecraftNamespace(namespacedArgumentType));
            }

            if ((flags & CUSTOM_SUGGESTIONS_FLAG) != 0) {
                final String suggestionType = Key.stripMinecraftNamespace(wrapper.read(Types.STRING));
                wrapper.write(Types.VAR_INT, suggestionTypeId(suggestionType));
            }
        }

        wrapper.passthrough(Types.VAR_INT); // Root node index
    }

    private void handleArgument(final PacketWrapper wrapper, final String namespacedArgumentType, final String argumentType) {
        if (argumentType.equals("brigadier:string")) {
            // One argument type per string type instead of a property
            final int stringType = wrapper.read(Types.VAR_INT);
            final String mappedArgumentType = stringType >= 0 && stringType < STRING_ARGUMENT_TYPES.length ? STRING_ARGUMENT_TYPES[stringType] : "greedy_string";
            wrapper.write(Types.VAR_INT, mappedArgumentTypeId(mappedArgumentType));
            return;
        }

        wrapper.write(Types.VAR_INT, mappedArgumentTypeId(handleArgumentType(namespacedArgumentType)));
        if (argumentType.equals("time")) {
            // Now sent as bounds with a set of optional values
            final int min = wrapper.read(Types.INT);
            wrapper.write(Types.BYTE, (byte) 0x01); // Has min
            wrapper.write(Types.INT, min);
        } else if (CENTERED_POSITION_ARGUMENT_TYPES.contains(argumentType)) {
            wrapper.write(Types.BOOLEAN, true); // Center integer coordinates, which older clients always do
        } else if (CONTEXT_ARGUMENT_TYPES.contains(argumentType)) {
            wrapper.write(Types.VAR_INT, GENERIC_CONTEXT_KEY_SET);
        } else {
            handleArgument(wrapper, namespacedArgumentType);
        }
    }

    private int suggestionTypeId(final String suggestionType) {
        for (int i = 0; i < SUGGESTION_TYPES.length; i++) {
            if (SUGGESTION_TYPES[i].equals(suggestionType)) {
                return i;
            }
        }
        return 0; // Unknown providers have always been asked from the server
    }
}
