//! Playback engine internals. Unified decoder -> DSP -> AAudio/mock output + state machine.
pub mod cue_preview;
pub mod playback;
pub(crate) mod snippet_player;
pub mod state;
