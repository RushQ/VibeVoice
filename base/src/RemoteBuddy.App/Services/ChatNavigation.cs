// SPDX-License-Identifier: GPL-3.0-only
// VibeVoice: retain the original window checks, omit remote navigation commands.
namespace RemoteBuddy.App.Services;

internal static class ChatNavigation
{
    internal static bool IsChat(ForegroundApplication? app) =>
        app is { WindowHandle: not 0, ProcessId: > 0 } current &&
        string.Equals(Path.GetFileName(current.ExecutablePath), "ChatGPT.exe", StringComparison.OrdinalIgnoreCase) &&
        string.Equals(current.PackageFamilyName, "OpenAI.Codex_2p2nqsd0c76g0", StringComparison.OrdinalIgnoreCase);

    internal static bool CanUseWindow(ForegroundApplication target, ForegroundApplication? now) =>
        IsChat(target) && IsChat(now) && now?.ProcessId == target.ProcessId && now?.WindowHandle == target.WindowHandle;
}
