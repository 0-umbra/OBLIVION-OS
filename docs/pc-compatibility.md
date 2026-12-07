# PC compatibility and work-oriented workspace

Research note, 7 December 2026. This is an assessment, not a compatibility promise or legal advice. OBLIVION OS currently runs Android code only; it does not include Wine, Box64, Windows or PC games.

## Feasibility on Moto E13

A local compatibility stack is technically possible on *some* Android devices: [Winlator's source](https://github.com/brunodev85/winlator) describes an Android app combining Wine and Box86/Box64. It does not establish that a particular game works on this phone. [Box64](https://github.com/ptitSeb/box64) translates x86-64 user-space code for ARM64/Linux; Wine supplies Windows API compatibility rather than a Windows installation. A device must actually expose a usable 64-bit Android ABI; an ARM-capable processor alone does not prove its installed Android build is 64-bit. 32-bit x86 titles require a separately verified 32-bit path.

The Moto E13 uses a Unisoc T606 with Cortex-A75/A55 cores and a Mali-G57 MP1 GPU, according to [Motorola's specifications](https://en-us.support.motorola.com/app/answers/detail/a_id/175713/p/7901,7906/). The device has multiple memory/storage configurations: do not equate advertised or virtual RAM with physical RAM available to a game. Android Go and a low-end GPU add memory pressure and throttling risks. Actual ABI, free storage, Vulkan features, driver compatibility, performance and battery/thermal behavior must be measured on the user's specific device. No such device testing has been performed here.

Graphics translation is a separate problem: [DXVK](https://github.com/doitsujin/dxvk) translates Direct3D 8–11 to Vulkan, but depends on suitable Vulkan features and drivers. Winlator's graphics choices and driver support differ by device; Turnip targets Adreno rather than the E13's Mali GPU. A Vulkan version string alone is not evidence that a particular D3D game or DXVK version will work. Some games require other APIs, anti-cheat, DRM or kernel functionality that may not work at all.

A [Winlator fork's published guidance](https://github.com/winebox64/winlator) mentions at least 2 GB free storage and 1 GB available RAM, with results varying by device and game; these are not guarantees or Moto E13 measurements. The runtime, root filesystem, shaders and games can require substantially more. Reliable general Windows game execution on the E13 cannot be promised and is **not a deliverable of this PR**.

## Licensing and security

Wine's own [license](https://source.winehq.org/git/wine.git/?a=blob&f=LICENSE&hb=HEAD) is LGPL 2.1-or-later; Box64's repository identifies MIT; DXVK uses the [zlib license](https://github.com/doitsujin/dxvk/blob/master/LICENSE). Winlator and each included runtime, dependency, binary, driver, font or asset must be audited individually, including notices, corresponding source and applicable redistribution obligations. These licenses do not grant rights to game files, Windows components, firmware, proprietary drivers or third-party assets. Users must supply lawfully obtained games and any necessary rights. Isolate untrusted software and avoid unnecessary storage access; compatibility layers are not a security boundary for hostile code.

## Future architecture, not implemented

If pursued later, research should live in a separate opt-in module with explicit ABI and Vulkan checks, independently built/versioned components, provenance and license manifests, user-selected storage, no root, clear resource budgets, crash recovery and a per-device/per-game test matrix. Benchmark startup, memory pressure, thermal behavior and real Mali drivers on E13 before recommending even a limited compatibility list. Do not download runtimes or games silently. No hosted/cloud PC is proposed.

## Work-oriented Android workflows

The current shell opens a user-granted SAF folder and delegates supported files to Android document handlers. The Browser and Downloads shortcuts delegate to installed Android apps. The separate Web Workspace is an embedded WebView in an internal window, not full desktop Chrome. Web productivity depends on an installed browser and the chosen service's own terms and connectivity; the app does not provide a hosted service. Downloads are managed by Android's installed downloads UI, not by a built-in Windows-style manager. Keyboard, pointer, window focus and drag behaviors remain subject to device testing. File operations beyond browsing and opening are future work and must respect provider capabilities and grants.

An Application Center and Game Center are not implemented. Future discovery could offer user-initiated links to trusted sources and installed-app integrations without promising that Windows packages can be installed or run. Do not add fake game installers, arbitrary embedded Android apps or copyrighted game data.
