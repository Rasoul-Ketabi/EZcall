"""Exercise an already running local responder without dialing or opening a microphone."""
import socket
import uuid

from responder import FRAME, HEADER, NOTES, SILENCE, tone


def read_exact(sock, count):
    data = bytearray()
    while len(data) < count:
        block = sock.recv(count - len(data))
        if not block:
            raise ConnectionError("Responder closed the stream early")
        data.extend(block)
    return bytes(data)


def check():
    with socket.create_connection(("127.0.0.1", 9092), timeout=3) as sock:
        sock.sendall(HEADER.pack(1, 16) + uuid.uuid4().bytes)
        audio = HEADER.pack(0x10, FRAME.size)
        for source, target in NOTES.items():
            for sample, expected in ((SILENCE, SILENCE), (tone(source), tone(target)), (tone(target), SILENCE)):
                sock.sendall(audio + sample)
                if read_exact(sock, len(audio) + FRAME.size) != audio + expected:
                    raise ValueError("Unexpected AudioSocket frame")
        sock.sendall(HEADER.pack(0, 0))
    print("Local responder passed 12 checks. No telephone call was placed.")


if __name__ == "__main__":
    check()
