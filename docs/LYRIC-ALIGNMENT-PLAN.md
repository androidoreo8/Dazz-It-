# Word-by-word lyric timing with an alignment model

Plan only. Approved by the owner on 2027-01-01. Work starts after the beta, alongside Mixxit+ (stem separation). Nothing here is built.

## Goal

Turn line-timed lyrics, and later untimed lyrics, into word-timed lyrics by listening to the song. One step, all on the device.

## Decisions

- Use a lyric alignment model, not a text LLM. A text model cannot hear when a word is sung. An LLM may only help with text: clean-up, translation, readings.
- Order: line-timed to word-timed first. Untimed to word-timed second, as it is harder (long intros, repeated choruses, ad-libs).
- Separate the voice first and share that step with Mixxit+.
- Optional download. Runs once per song and saves the result. Slow devices (Surfans, A04) prepare while charging only.
- The listener's own files first. No streamed audio is captured or fetched.
- Today's model-free timing stays as the fallback. Supplied word timing is never replaced, unsure matches stay line-timed, and results are labelled as estimated.

## Before choosing a model

- Test several on free songs in English, Japanese, Korean, Chinese and mixed lyrics, with and without voice separation.
- Compare each with today's model-free timing. Measure word error in milliseconds, time per song, memory and download size on the S24, Y700, A04 and Surfans.
- Check the licences of the code, the weights and the training data.
