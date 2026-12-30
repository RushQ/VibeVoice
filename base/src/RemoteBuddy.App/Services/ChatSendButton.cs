// SPDX-License-Identifier: GPL-3.0-only
using System.Diagnostics;
using System.Runtime.InteropServices;
using RemoteBuddy.Core.Diagnostics;

namespace RemoteBuddy.App.Services;

[ComImport, Guid("FB377FBE-8EA6-46D5-9C73-6499642D3059")]
[InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
internal interface IUIAutomationInvokePattern
{
    void Invoke();
}

// Only an explicit single OK in the desktop ChatGPT composer may take this route.
// Never inspect draft text, click by position, synthesize Enter, retry, or change focus.
internal sealed class ChatSendButton
{
    private int generation, busy;
    internal void Cancel() => Interlocked.Increment(ref generation);

    internal static bool IsSend(string? name) =>
        name?.Trim() is "发送" or "发送消息" or "傳送" or "傳送訊息" or "Send" or "Send message" or
            "引导" or "引導" or "Steer" or "排队" or "排隊" or "加入队列" or "加入佇列" or "Queue";

    internal static bool StillSameSubmit(string? original, string? current) =>
        IsSend(original) && string.Equals(original, current, StringComparison.Ordinal);

    internal static bool Eligible(string? name, string? css, bool enabled, bool visible) =>
        enabled && visible && IsSend(name) &&
        css?.Split(' ').Contains("size-token-button-composer") == true;

    internal static string Dispatch(int matches, Func<bool> stillValid, Action? send)
    {
        if (matches != 1 || send == null) return "no_unique_send";
        if (!stillValid()) return "changed";
        send();
        return "invoked";
    }

    internal Task RequestAsync(ForegroundApplication target, Func<bool> safe)
    {
        if (Interlocked.CompareExchange(ref busy,1,0) != 0) return Task.CompletedTask;
        int ticket = Volatile.Read(ref generation);
        var timer = Stopwatch.StartNew();
        bool Current() => ticket == Volatile.Read(ref generation) && timer.ElapsedMilliseconds < 600 &&
            safe() && ChatNavigation.CanUseWindow(target, ForegroundApplication.Capture());
        return Task.Run(() =>
        {
            string result = "unavailable";
            try { result = FindAndInvoke(target, Current); }
            catch (Exception e) { result = $"provider_{e.GetType().Name}_0x{e.HResult:X8}"; }
            finally
            {
                Volatile.Write(ref busy,0);
                AppLogger.Info($"ChatGPT OK send button: result={result}, elapsedMs={timer.ElapsedMilliseconds}", "ChatSendButton");
            }
        });
    }

    internal static string FindAndInvoke(ForegroundApplication target, Func<bool> current, Action<string>? invoked = null)
    {
        if (!current()) return "changed";
        var uia = NativeUiAutomation.Create();
        var editor = uia.GetFocusedElement();
        if (editor == null || editor.CurrentProcessId != target.ProcessId ||
            editor.CurrentControlType != UiaIds.ControlTypeEdit || editor.CurrentIsPassword != 0 ||
            editor.CurrentIsOffscreen != 0 || editor.CurrentIsEnabled == 0 ||
            !editor.CurrentClassName.Split(' ').Contains("ProseMirror")) return "no_focused_composer";
        var group = uia.ControlViewWalker.GetParentElement(editor);
        if (group == null || group.CurrentProcessId != target.ProcessId) return "no_group";
        var buttons = group.FindAll(UiaIds.TreeScopeDescendants,
            uia.CreatePropertyCondition(UiaIds.PropertyControlType, UiaIds.ControlTypeButton));
        if (buttons.Length is 0 or > 24) return "unexpected_group";
        bool Match(IUIAutomationElement b) =>
            b.CurrentProcessId == target.ProcessId && Eligible(b.CurrentName, b.CurrentClassName,
                b.CurrentIsEnabled != 0, b.CurrentIsOffscreen == 0) &&
            !b.CurrentBoundingRectangle.IsEmpty &&
            AppComposerFocus.IsButtonAdjacentToEditor(editor.CurrentBoundingRectangle, b.CurrentBoundingRectangle);
        IUIAutomationElement? chosen = null;
        int count = 0;
        string? original = null;
        for (int i=0; i<buttons.Length; i++)
        {
            var button = buttons.GetElement(i);
            if (!Match(button)) continue;
            original = button.CurrentName;
            if (!IsSend(original)) return "changed";
            chosen = button;
            ++count;
        }
        if (count != 1 || chosen == null) return "no_unique_send";
        if (chosen.GetCurrentPattern(10000) is not IUIAutomationInvokePattern invoke) return "no_invoke";
        var result = Dispatch(count, () => editor.CurrentHasKeyboardFocus != 0 && Match(chosen) && current() &&
            chosen.CurrentIsEnabled != 0 && chosen.CurrentIsOffscreen == 0 &&
            StillSameSubmit(original, chosen.CurrentName), invoke.Invoke);
        if (result == "invoked") invoked?.Invoke(original!);
        return result;
    }
}
