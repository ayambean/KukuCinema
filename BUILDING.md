# 从源码构建

用户安装请优先使用 Release；本页面向维护者。源码包只包含分享版，和开发者家庭的安装数据、签名身份分离。

## 电脑服务与测试

使用 Python 3.14，在虚拟环境安装 `desktop/runtime-requirements.txt`；Windows 再安装 `desktop/windows-runtime-requirements.txt`。依赖版本固定，升级后需重新测试。完整媒体测试需要电脑已安装 FFmpeg 并可在 PATH 中找到；Linux CI 使用 Ubuntu 仓库安装它。Mac / Linux 在项目根目录执行：

```sh
python -m unittest discover -s tests -p 'test_*.py' -v
python desktop/engine.py self-test
```

Windows 的测试应运行 `python -m unittest discover -s tests -p test_cross_platform.py -v` 和 `python desktop/engine.py self-test`；其余 Mac 服务测试不代表 Windows 行为。

`self-test` 使用临时数据及本机监听端口。它不等于完成 Windows 计划任务或电视硬件测试。

## Android APK

当前最小 API 26；编译使用 Android SDK platform 28、Build Tools 35.0.0 和 JDK 17。APK 无第三方原生播放库。准备好 SDK 后，将 `JAVA_HOME` 指向 JDK，`ANDROID_BUILD_TOOLS` 指向具体 build-tools/35.0.0 目录，`ANDROID_JAR` 指向 platforms/android-28/android.jar。

首次自行构建请生成自己的签名密钥（命令会交互询问密码）：

```sh
mkdir -p .keys
keytool -genkeypair -keystore .keys/release.p12 -storetype PKCS12 -alias kuku -keyalg RSA -keysize 3072 -validity 3650
```

设置 `KUKU_KEYSTORE` 为这个文件的绝对路径；将密码放入 `KUKU_KEYSTORE_PASSWORD` 环境变量，通过终端隐藏输入或 CI Secret 提供，不写进脚本 / Issue / 仓库。然后执行：

```sh
python scripts/build.py --profile share
```

Mac / Linux 的 Java 核心测试另需 Maven Central 的 `org.json:json:20240303`，将 jar 位置设为 `JSON_JAR`，安装 Node.js 后执行 `python scripts/test.py`。Android UI 测试资源配置见 `tests/tv-ui/pom.xml`，另有分享版离线 TTS 测试。macOS 打包路径目前仍面向 Apple 芯片构建环境；Windows 本机不能直接运行依赖 Mac 工具链的 DMG 构建。

**保管好签名密钥。** 新密钥不能覆盖其他人的已签名安装包；不要为解决签名冲突直接卸载有数据的影院。发布维护者需使用持续一致的签名身份，先做应用数据备份和迁移安排。

## 1.6 交互回归

先完成分享版 APK 构建并运行核心测试。电脑片库集成测试只使用临时片库。带章节的用例需要能在 PATH 中找到 FFmpeg。

```sh
python3 scripts/test_mac_integration.py --chapters
python3 scripts/test_discovery_integration.py
python3 scripts/test_network_runtime.py --share
python3 scripts/test_new_family.py --share
```

第三条命令需要 Node.js、Playwright、Chrome 和 WebKit。测试只在本机临时回环端口上运行，每组独立分配，结束后自动释放。把 Robolectric 及其运行依赖放进 `build/tv-ui-deps`，其中应包含所需 AAR 解出的 classes.jar。将 `KUKU_MAVEN_REPO` 指向本地 Maven 缓存目录。测试从已签名 APK 内加载管理页面，用临时目录模拟电视，覆盖传片、计划与作息、跨页折叠及撤销、模拟播放器遥控和加密迁移。无需访问家庭账户或真实电视。

## 电脑安装包

完整固定版本及工具布局见 `desktop/BUILD.txt`。Mac：官方 Python 隔离运行时、PyInstaller、Swift / AppKit、codesign 和 hdiutil。Windows：官方嵌入式 Python x64、锁定版本 wheels 与 WinForms；可以在 Mac 组装，但必须再到 Windows 实测。

```sh
python scripts/package_desktop.py
python scripts/package_windows.py
python scripts/verify_share_package.py
python scripts/verify_windows_package.py
```

这些脚本不自动安装构建工具。校验结果写到本地 build/audits，不能当作跨平台实机认证。CI 只运行它实际配置的检查，不自动发布 Release。
