Wake word models from openWakeWord v0.5.1 by David Scripka
(https://github.com/dscripka/openWakeWord):

- melspectrogram.tflite, embedding_model.tflite: Apache License 2.0
- hey_jarvis_v0.1.tflite: Creative Commons BY-NC-SA 4.0 (non-commercial use only)

melspectrogram.tflite is modified: its stored input shape is [1, 1760] instead of [1, 1]
(the shape signature is unchanged), because LiteRT on Android prepares the model when it
loads it and a 1-sample input cannot be prepared. Scores are identical to the original.

J.A.R.V.I.S uses them for personal, non-commercial use.

"Ja sir?" (res/raw/ja_sir.ogg) was generated with Piper TTS using the voice sv_SE-nst-medium
(KBLab, National Library of Sweden; trained on the NST dataset, CC0), with light reverb added.
