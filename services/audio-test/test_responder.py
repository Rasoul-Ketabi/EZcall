import asyncio
import unittest

from responder import FRAME, HEADER, NOTES, SILENCE, respond, tone, translate


class ResponderTests(unittest.IsolatedAsyncioTestCase):
    def test_translation_rejects_replies_silence_and_unrelated_audio(self):
        for hz, target in NOTES.items():
            reply = translate(tone(hz))
            self.assertEqual(reply, tone(target))
            self.assertEqual(translate(reply), SILENCE)
        self.assertEqual(translate(SILENCE), SILENCE)
        self.assertEqual(translate(tone(750)), SILENCE)

    async def exchange(self, packets):
        async with await asyncio.start_server(respond, "127.0.0.1", 0) as server:
            reader, writer = await asyncio.open_connection("127.0.0.1", server.sockets[0].getsockname()[1])
            try:
                for kind, data in packets:
                    writer.write(HEADER.pack(kind, len(data)) + data)
                writer.write(HEADER.pack(0, 0))
                await writer.drain()
                return await asyncio.wait_for(reader.read(), 2)
            finally:
                writer.close()
                await writer.wait_closed()

    async def test_fragmented_audio_and_dtmf(self):
        raw = tone(550)
        data = await self.exchange([(1, bytes(16)), (16, raw[:200]), (3, b"1"), (16, raw[200:] + SILENCE)])
        header = HEADER.pack(16, FRAME.size)
        self.assertEqual(data, header + tone(850) + header + SILENCE)

    async def test_bad_session_or_format(self):
        for packets in [[(16, tone(550))], [(1, bytes(12))], [(1, bytes(16)), (17, tone(550))],
                        [(1, bytes(16)), (16, b"x")]]:
            self.assertEqual(await self.exchange(packets), b"")
