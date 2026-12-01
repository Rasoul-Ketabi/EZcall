# BLE audio comparison on paired devices

Use a debug Sender and the same Receiver build throughout. Pair them normally. No SIM call or SMS is needed. The in-app simulated call sends a tone and returns microphone audio over BLE. Run the same 20 ms **Test call** in both conditions. Keep the phones in the same position, enable the same microphone permission and audio output, and repeat each condition under the same radio and screen conditions.

From PowerShell at the repo root, configure the first session:

```powershell
./tests/ble-media-benchmark.ps1 -SenderSerial SENDER_SERIAL -Mode Gatt
```

Stop and start the relay in Sender, wait for the connection, run the simulated call, answer on Receiver and end the test. Save the logs immediately:

```powershell
./tests/ble-media-benchmark.ps1 -SenderSerial SENDER_SERIAL -ReceiverSerial RECEIVER_SERIAL -Capture > gatt.log
```

Repeat after setting `-Mode CoC`, and save to `coc.log`. For iPhone omit `-ReceiverSerial` and save the iPhone's call audio report in addition to Sender's log. Use the same packet size in both runs. Confirm the Sender log reports `media=gatt` or `media=coc` at audio setup, and inspect `EzcallBleMedia` for fallback during the run. A fallback run is useful as a recovery check and needs its own label.

Match each simulated call by its test ID. Compare queue delay, received sequence gaps, missed deadlines, underruns, and the interval from cue playback to microphone echo playback on the same device. These timings include the app's playout and audio processing. End-to-end acoustic latency needs synchronized recording or external measurement.
