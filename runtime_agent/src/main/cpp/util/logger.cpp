// Copyright 2026 Falcompose Project. All rights reserved.
//
// Logger implementation file.
//
// Current Phase 1 implementation uses only macros (see logger.h).
// This .cpp exists so the build system always has a compilation unit
// for the util/ directory. Future extensions go here:
//   - File-backed log persistence.
//   - In-memory ring-buffer for diagnostics dump.
//   - Log level runtime filtering.
//   - Per-module tag overrides.

#include "logger.h"

// Currently nothing to implement — all logging is macro-based.
// Keep this file; it anchors the util/ compilation unit.
