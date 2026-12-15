"""Local-only Asterisk AudioSocket responder for attended EZcall lab calls."""
import asyncio
import math
import struct
import time

# Only the caller challenge frequencies are accepted. Responses cannot trigger another response.
NOTES = {550: 850, 1050: 1350, 1550: 1850, 2150: 2450}
RATE = 8000
FRAME = struct.Struct("<160h")
HEADER = struct.Struct(">BH")
COEFFICIENTS = {hz: 2 * math.cos(2 * math.pi * hz / RATE) for hz in NOTES}
SILENCE = bytes(FRAME.size)


def power(samples, coefficient):
    a = b = 0.0
    for sample in samples:
        a, b = sample + coefficient * a - b, a
    return a * a + b * b - coefficient * a * b


def translate(frame):
    samples = FRAME.unpack(frame)
    energy = sum(x * x for x in samples)
    if energy < len(samples) * 64 ** 2:
        return SILENCE
    for hz, coefficient in COEFFICIENTS.items():
        if power(samples, coefficient) >= 0.14 * len(samples) * energy:
            return REPLIES[hz]
    return SILENCE


def tone(hz):
    return FRAME.pack(*(round(3900 * math.sin(2 * math.pi * hz * i / RATE)) for i in range(160)))


REPLIES = {hz: tone(reply) for hz, reply in NOTES.items()}


async def respond(reader, writer):
    started = time.monotonic()
    stream_started = False
    pending = bytearray()
    try:
        # Asterisk supplies paced, signed linear audio. Never record or echo the payload.
        async with asyncio.timeout(90):
            while time.monotonic() - started < 90:
                kind, length = HEADER.unpack(await reader.readexactly(HEADER.size))
                if kind in (0, 255) or length > 3200:
                    return
                payload = await reader.readexactly(length)
                if not stream_started:
                    if kind != 1 or length != 16:
                        return
                    stream_started = True
                    continue
                if kind == 3 and length == 1:
                    continue
                if kind != 0x10 or not length or length % 2:
                    return
                pending.extend(payload)
                while len(pending) >= FRAME.size:
                    response = translate(pending[:FRAME.size])
                    del pending[:FRAME.size]
                    writer.write(HEADER.pack(0x10, len(response)) + response)
                    await writer.drain()
    except (TimeoutError, asyncio.IncompleteReadError, ConnectionError):
        pass
    finally:
        writer.close()


async def main():
    server = await asyncio.start_server(respond, "127.0.0.1", 9092, limit=8192)
    async with server:
        await server.serve_forever()


if __name__ == "__main__":
    asyncio.run(main())
