# OBLIVION OS Windows File Manager

Based on [BrunoSX's WFM](https://github.com/brunodev85/wfm/tree/6b78ff3bf9d36b19a09c7870d42548106cac1334), published under the included MIT license. The CDIO headers retain their own notices. The build links against the `libcdio.dll` already shipped with the app; it does not replace the DLL, the original WFM, the Wine shell, or data directories.

Build with MinGW-w64. From the repository root, extract the original shipped DLL with `python3 tools/brand_file_explorer.py --check --runtime-dir /tmp/wfm-build` (requires `pefile` and `zstandard`), then `make -C guest/wfm OUT=/tmp/wfm-build`. The Android integration installs the new app-owned executable alongside the legacy WFM.
