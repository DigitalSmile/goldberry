package dev.goldberry.media.bitstream.av1.obu;

import dev.goldberry.media.bitstream.av1.SequenceHeader;
import dev.goldberry.media.bitstream.av1.frame.Frame;
import dev.goldberry.media.bitstream.av1.frame.UncompressedHeader;

/// What an OBU carries, read: one record per kind of OBU the decoding
/// process reads, and [Unparsed] for the others.
public sealed interface ObuContent
        permits SequenceHeader, TemporalDelimiter, UncompressedHeader, TileGroup, Frame, Metadata, Unparsed {}
