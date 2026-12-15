# EZcall digital test responder

[راهنمای راه‌اندازی خط تست](SETUP.fa.md) · [Asterisk context](extensions-ezcall-test.conf) · [systemd unit](ezcall-audio-test.service)

This optional Python 3.11+ process speaks the [Asterisk AudioSocket protocol](https://docs.asterisk.org/Configuration/Channel-Drivers/AudioSocket/) on loopback. Run `python -B -m unittest -v` in this directory to test it, or `python -B responder.py` on the Asterisk host to serve attended tests. No third-party Python packages are needed.

The responder does not place calls or provide a phone number. Use an authorized lab line with a connected, consented call to the Sender SIM. The mobile app expects an incoming call answered on the selected Receiver. Only attach the responder to the dedicated test channel. Keep the listener on localhost. No credentials, registration or general inbound routing are configured here.

For an already answered test channel, the dialplan application is [AudioSocket](https://docs.asterisk.org/Latest_API/API_Documentation/Dialplan_Applications/AudioSocket/). Supply a unique stream UUID with your PBX. An example for an isolated test context follows.

```ini
[ezcall-test-connected]
exten => s,1,AudioSocket(${EZCALL_TEST_UUID},127.0.0.1:9092)
 same => n,Hangup()
```

Set `EZCALL_TEST_UUID` on the channel before entering this context. The process expects the UUID header followed by 8 kHz, mono, signed little-endian PCM. It processes 20 ms frames and returns a synthesized note only for a matching challenge tone. Input frequencies 550, 1050, 1550 and 2150 Hz map to 850, 1350, 1850 and 2450 Hz respectively. Silence and unrecognized audio yield silence. The process keeps no recording and closes the socket after 90 seconds at most. Asterisk hangup behavior depends on the dialplan.

A positive result indicates a transformed sequence came back through cellular capture. Intelligibility, acoustic leakage and the quality of an ordinary conversation need a separate check. The challenge is a signal check and provides no identity authentication.
