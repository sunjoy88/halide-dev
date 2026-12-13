# Contributing

Contributions welcome — bug reports, device compatibility notes, and PRs.

## Ground rules

- Keep `core-domain` framework-light: contracts and data models only.
- New subsystems go behind an interface in `core-domain`, bound with Hilt in their own module.
- The native render thread owns all EGL/GL/encoder state; cross-thread work goes through the
  command queue in `native_pipeline.cpp` — never touch GL from JNI callers directly.
- `pushFrame` is hot-path (30fps RAW): no allocation, no locking beyond the ring buffer.
- Prefer live-applicable settings; only sensor-id/raw-size changes should restart the session.
- Test on a real arm64 device; the pipeline doesn't run on x86 emulators.

## Device compatibility reports

If you run this on a non-Vivo device, please open an issue with the `ProbeReport` output
(sensor ids, RAW sizes, CFA pattern, timestamp source) and whether CFR holds — quirk tables
live in `core-camera` and grow from these reports.

## Style

- Kotlin: idiomatic, coroutines/Flow, no blocking on main.
- C++20, RAII, `LOGI/LOGW/LOGE` macros for logging.

## Commit messages & automatic release changelogs

Every tagged release automatically builds its GitHub Release notes and website changelog from `CHANGELOG.md` (when present) or directly from the commits since the previous tag via `tools/generate_release_notes.py`. Writing clear, descriptive commits ensures users see accurate **Features Added** and **Issues Fixed** entries without manual rewrites.

Use Conventional Commit format with a concrete, user-facing description:

```text
<type>(<scope>): <specific imperative summary>

<optional 1-2 sentence explanation of why / user-visible impact>
```

- **Types**:
  - `feat` → listed under **Features Added**
  - `fix` → listed under **Issues Fixed**
  - `perf`, `ui`, `refactor`, `docs`, `ci`, `build` → listed under **Improvements & Changes**
- **Scopes**: `camera`, `shader`, `encoder`, `photo`, `ui`, `darkroom`, `film`, `pages`, `ci`.
- **Good examples**:
  - `feat(camera): add Standard YUV fallback for non-RAW phones and auxiliary lenses`
  - `fix(camera): preserve device orientation and apply selected aspect ratio crop to saved photos and videos`
  - `fix(camera): recover automatically from vivo Android 17 error 4 and unknown physical camera IDs`
- **Avoid vague messages** like `fix bug`, `update files`, or `wip`.

Enable the repository commit template locally:

```bash
git config commit.template .gitmessage
```

