# VibeVoice

**用手机说话，把文字送到 Windows 光标处。**

打开电脑的输入框，在手机上说一句。文字填到电脑，手机保留预览。接着说会追加新内容，想改字时可以直接在手机上滑动删除。点「回车」才会向当前应用发出回车操作。

<p>
  <img src="docs/images/dictation.png" width="300" alt="按住说模式，语音大键、预览和删除操作">
  &nbsp;
  <img src="docs/images/expanded.png" width="300" alt="展开预览后，保留同一位置的语音大键">
</p>

*界面示例使用合成文字。左图为日常听写，右图为展开预览。*

Android 手机使用当前输入法完成识别。VibeVoice 通过蓝牙把文字和操作传给配套的 Windows 接收端，也可把电脑输入框中可读的内容同步回手机。项目不包含语音模型，无需配置语音 API Key。

[构建与安装](#构建与安装) · [大按键配置](#启用大按键) · [隐私与边界](#隐私与边界) · [贡献指南](CONTRIBUTING.md)

## 怎么用

| 你想做的事 | 操作 |
| --- | --- |
| 快速说一句 | 选「按住说」，按住大键，松手结束。向上滑出大键可取消。可打开「换行」让每段另起一行。 |
| 连续讲一段 | 选「点按说」，点一下开始，再点一下结束。可切换到「先预览」，确认后才填入电脑。 |
| 边看边改 | 选「编辑听写」，用手机输入法听写、改字、插入常用语，再填入电脑。 |
| 修改已上屏的字 | 在可核对的输入框中点删除键退一字，左滑预览删除范围，右滑恢复，上滑清除可操作的范围。 |
| 在两台电脑间切换 | 分别绑定工作电脑和家庭电脑。回到前台时尝试自动重连，也可从顶部电脑菜单手动切换。 |

**上屏和发送是两个动作。** 上屏只把文字放入输入框。「回车」的结果由目标应用决定，可能发送消息，也可能换行。首次使用请在记事本空白页试打。

## 构建与安装

本版提供源码，包含 Android **3.11.1** 和 Windows 接收端 **3.11.0**。安装包由你在本机生成。需要带经典蓝牙的 Windows x64 电脑和 Android 9 或以上手机。

### 1. 准备工具

- Windows 10 2004 或以上，PowerShell 7，.NET SDK 10.0.404（见 [global.json](base/global.json)）。
- JDK 17、Android SDK Platform 35、Build Tools 35.0.0。设置 `JAVA_HOME` 和 `ANDROID_HOME` 指向本机目录。
- 构建 Windows 端首次还原依赖时需要联网。手机端直接用 JDK 和 Android SDK 编译。

### 2. 从源码构建

在 PowerShell 7 运行以下命令。

```powershell
git clone https://github.com/RushQ/VibeVoice.git
Set-Location VibeVoice
.\publish.ps1
.\build-phone.ps1
```

- 电脑端生成 `dist\PC\RemoteBuddy.Phone.exe`。可直接运行。希望开机启动时再用同目录的 `Install.cmd`，它会安装到当前用户目录，并创建桌面和启动快捷方式。
- 手机端生成 `dist\VibeVoice-3.11.1.apk`。复制到手机后安装。首次构建时在本机 `%LOCALAPPDATA%\VibeVoice\LocalSigning` 生成签名材料，后续更新请使用同一签名。不同签名无法直接覆盖安装，卸载会清除本地数据。
- 只检查编译时可用 `.\build-phone.ps1 -CheckOnly`，不会生成签名密钥。

### 3. 连接并输入

1. 在系统蓝牙设置中配对手机和电脑，运行 Windows 接收端「语音上屏」。
2. 打开手机 VibeVoice，允许连接附近设备。点顶部电脑图标，选工作电脑或家庭电脑，再选已配对的电脑。
3. 首次绑定时核对两端显示的六位数字，确认一致后在电脑上允许。系统蓝牙配对和应用授权分别完成，后续连接沿用授权。
4. 在电脑记事本放好光标，先用手机「编辑听写」测试。只用这个模式无需 USB 调试。

## 启用大按键

「按住说」和「点按说」通过 Android 测试会话操作输入法的语音键。**当前随附的 USB 启动器限定 vivo X200 Pro（V2405A）主用户**。其他机型可以先用编辑听写。豆包、微信输入法等的按键位置和响应行为会随版本、键盘布局及系统变化。

1. 在同一台电脑完成上述两端构建。使用 Android SDK Manager 安装官方 Platform-Tools。
2. 只在自己信任的电脑上为手机授权 USB 调试。接上数据线，解锁手机，打开 VibeVoice，保存尚未提交的草稿。
3. 在仓库根目录运行以下命令。第一条从本机 SDK 准备启动器，登记这次构建的 APK 校验值。第二条启动会话，可能重新打开手机应用。

```powershell
& '.\dist\PC\大键启动器\Setup.ps1'
& "$env:LOCALAPPDATA\RemoteBuddy\Phone\Talk\Start-Talk.ps1"
```

4. 按手机提示确认允许使用的输入法。先试一句，观察系统麦克风标记和电脑输入结果。启动后日常听写使用蓝牙。手机重启或会话失效后，需再次接线恢复。更换 APK 后重新运行配置步骤。

如不需要大键，可关闭「接线自动恢复大键」并撤销 USB 调试授权。输入法只在结束时返回结果时，手机预览也会等到结束才更新。

## 隐私与边界

- **语音**由选中的手机输入法处理。VibeVoice 的 Android 清单未申请录音或互联网权限。输入法可能自行联网，语音处理以对应服务的设置为准。
- **文字**经已配对、已授权的蓝牙连接双向传输。开启「跟随电脑输入框」时，语音页在前台会读取当前受支持输入框的文字、光标和选区。普通短框最多读取 4096 个 UTF-16 单元，Word、WPS 文档及长文仅取光标前的片段。可在设置关闭。
- **本地记录**包含手机端加密保存的听写历史和草稿，可调整历史容量或关闭保存。电脑回读的预览内容不写入听写历史。请勿将配对资料、签名文件、草稿或诊断日志提交到仓库。
- **兼容性**取决于应用暴露的 Windows UI Automation 信息。密码框、只读区域、终端和无法可靠核对的编辑器会限制部分操作。焦点变化、断连或删除范围不确定时，请先核对目标窗口。

## 开发与测试

| 路径 | 内容 |
| --- | --- |
| [mobile](mobile) | Android 界面、蓝牙、听写状态、同步预览和本地记录 |
| [base/src/RemoteBuddy.Phone](base/src/RemoteBuddy.Phone) | Windows 蓝牙接收端、输入框识别、上屏与编辑 |
| [tools/uiqa](tools/uiqa) | Android Robolectric 测试，首次运行需要 Python 3 和网络 |
| [tests](tests) | Windows 原生控件测试，使用独立测试窗口 |

```powershell
.\publish.ps1           # 还原、发布、自检和界面渲染
.\tests\native.ps1      # 先完成 Windows 发布
.\tools\uiqa\verify.ps1 # Android 交互与协议测试
```

## 来源与许可

本项目采用 [GPL-3.0-only](LICENSE)。Windows 端基于 [Remote Buddy for Windows](https://github.com/zfdang/remote-buddy-windows) 的部分源码，保留原作者声明。公开版把所需的窗口识别、应用适配和输入组件直接编入接收端，不再依赖上游完整桌面应用、HID 驱动或离线语音增强模型。详见 [第三方声明](THIRD_PARTY_NOTICES.md)。

VibeVoice 是独立的手机与电脑输入工具，与微软同名语音模型项目及所列输入法厂商无隶属关系。
