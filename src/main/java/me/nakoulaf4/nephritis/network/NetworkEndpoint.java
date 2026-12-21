package me.nakoulaf4.nephritis.network;

import io.netty.channel.Channel;

public interface NetworkEndpoint {
    Channel nephritis$channel();
}
