"""Run load.py over an isolated encrypted fixture. Requires pycryptodomex."""
import asyncio
import contextvars
import os
import secrets
import sys
from unittest.mock import patch

from Cryptodome.Cipher import AES

import load


connect = asyncio.open_connection
active = contextvars.ContextVar("current_local_player")


class Session:
    def __init__(self, reader, writer, key):
        self.reader = reader
        self.writer = writer
        self.send = AES.new(key, AES.MODE_CFB, iv=key, segment_size=8)
        self.receive = AES.new(key, AES.MODE_CFB, iv=key, segment_size=8)
        self.active = False

    def write(self, data):
        self.writer.write(self.send.encrypt(data) if self.active else data)

    async def readexactly(self, size):
        data = await self.reader.readexactly(size)
        return self.receive.decrypt(data) if self.active else data

    def close(self):
        self.writer.close()


async def encrypted_connection(host, port):
    if (host, port) != ("127.0.0.1", 32658):
        raise ValueError("This fixture requires the local benchmark server")
    reader, writer = await connect(host, port)
    session = Session(reader, writer, active.get())
    return session, session


def client_class(keys):
    class EncryptedPlayer(load.Player):
        def __init__(self, number, codec):
            super().__init__(number, codec)
            self.number = number
            self.seen = self.large_frames = self.large_bytes = 0

        async def run(self):
            token = active.set(keys[self.number])
            try:
                await super().run()
            finally:
                active.reset(token)

        def handle(self, data):
            if self.phase == "login":
                kind, start = load.parse(data)
                if kind == 4:
                    tx, offset = load.parse(data, start)
                    length, pos = load.parse(data, offset)
                    if data[pos:pos + length] == b"nephritis_session_probe:ready":
                        # Minecraft can negotiate compression before Fabric's last query.
                        # Player.send adds the standard uncompressed-body marker if needed.
                        if self.writer.active or len(data) != pos + length:
                            raise RuntimeError(f"Unexpected cipher activation boundary, trailing={len(data)-pos-length}")
                        self.send(2, load.varint(tx) + b"\x01")
                        self.writer.active = True
                        return
                if kind == 2 and not self.writer.active:
                    raise RuntimeError("Server did not activate test encryption")
            # An envelope may call handle() repeatedly for the same outer frame.
            length = self.wire - self.seen
            self.seen = self.wire
            if length >= 8192:
                self.large_frames += 1
                self.large_bytes += length
            super().handle(data)

        def totals(self):
            counts = super().totals()
            counts.update(large_frames=self.large_frames, large_bytes=self.large_bytes)
            return counts

    return EncryptedPlayer


async def main():
    if not __debug__:
        raise RuntimeError("Validation must be enabled")
    label, clients, seconds, codec, *cmd = sys.argv[1:]
    count = int(clients)
    if not 2 <= count <= 16:
        raise ValueError("Choose 2 to 16 connections")
    keys = [secrets.token_bytes(16) for _ in range(count)]
    env = "NEPH_BENCH_LOCAL_CIPHERS"
    if env in os.environ:
        raise RuntimeError("Each launch generates its own test keys")
    os.environ[env] = b"".join(keys).hex()
    try:
        with patch.object(load, "Player", client_class(keys)), patch.object(asyncio, "open_connection", encrypted_connection):
            await load.run(cmd, label, count, int(seconds), int(codec))
    finally:
        del os.environ[env]


if __name__ == "__main__":
    asyncio.run(main())
