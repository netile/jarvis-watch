Wake word models from openWakeWord v0.5.1 by David Scripka
(https://github.com/dscripka/openWakeWord):

- melspectrogram.tflite, embedding_model.tflite: Apache License 2.0
- hey_jarvis_v0.1.tflite: Creative Commons BY-NC-SA 4.0 (non-commercial use only)

melspectrogram.tflite is modified: its stored input shape is [1, 1760] instead of [1, 1]
(the shape signature is unchanged), because LiteRT on Android prepares the model when it
loads it and a 1-sample input cannot be prepared. Scores are identical to the original.

J.A.R.V.I.S uses them for personal, non-commercial use.

"Ja sir?" (res/raw/ja_sir.pcm) was generated with Piper TTS using the British English voice
en_GB-alan-medium (Mycroft AI, all rights reserved; fine for this private personal app, do not publish or sell), slowed down and pitched down slightly.
