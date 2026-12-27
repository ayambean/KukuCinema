"""Prepare household-independent Android sources for both APK and source releases."""
from pathlib import Path
import shutil, re

def prepare(root, destination):
    ROOT=Path(root); APP=ROOT/'app'
    staged=Path(destination)
    if staged.exists():shutil.rmtree(staged)
    shutil.copytree(APP,staged);APP=staged
    shutil.rmtree(APP/'assets/voice',ignore_errors=True)
    shutil.copy2(ROOT/'desktop/share/Announcement.java',APP/'src/cn/family/cinema/Announcement.java')
    manifest=APP/'AndroidManifest.xml'
    manifest.write_text(re.sub(r'android:versionCode="[^"]+"','android:versionCode="75"',re.sub(r'android:versionName="[^"]+"','android:versionName="1.6.2beta3-share"',manifest.read_text())))
    page=APP/'assets/admin.html'
    text=re.sub(r'const APP_VERSION="[^"]+"','const APP_VERSION="1.6.2beta3-share"',page.read_text())
    text=text.replace('甜美女声','轻柔语调（系统语音）').replace('甜美女生','轻柔语调（系统语音）').replace('播音男声','低沉语调（系统语音）').replace('播音男生','低沉语调（系统语音）').replace('温柔女声','默认系统语音')
    text=text.replace('默认系统语音 · 婷婷','默认系统语音').replace('轻甜女声 · Flo','轻柔语调（系统语音）').replace('沉稳男声 · Reed','低沉语调（系统语音）')
    text=text.replace('Mac 上双击“打开家长管理.command”可自动打开电视最新地址。','在 Mac 部署助手中点击“打开家长端”可找到电视最新地址。').replace('在 Mac 上双击“配置Mac片库.command”，选择电影文件夹。','在 Mac 部署助手中选择电影文件夹并保存。')
    text=text.replace('设为默认首页后，电视就绪即进入影院，遥控器主页键也回到影院。使用“退出影院”可返回 TCL 原厂桌面，退出后不会反复弹回。关闭此项后，开机和主页键会转到原厂桌面；仍可从应用列表手动打开影院。','实际启动时间取决于电视系统及其后台启动权限。分享版不带私有默认首页兼容入口；可从原厂应用列表手动打开影院。')
    text=text.replace('默认首页模式保留 TCL 原厂桌面，可通过“退出影院”进入；','分享版保留原厂桌面；')
    for old,new in [('Mac 片库','电脑片库'),('Mac片库','电脑片库'),('Mac 中','电脑中'),('Mac 部署','电脑部署'),('Mac 上','电脑上'),('Mac 视频','电脑视频'),('Mac 地址','电脑地址'),('Mac 文件夹','电脑文件夹'),('Mac 连接','电脑连接')]:text=text.replace(old,new)
    page.write_text(text)
    privacy=APP/'assets/privacy.html'
    policy=privacy.read_text().replace('Mac','电脑').replace('当前版本仅供本家庭测试，由本机管理者处理反馈。','当前版本用于家庭局域网测试。问题反馈请通过项目仓库提供脱敏复现步骤；安全漏洞请按仓库 SECURITY.md 私下报告。不要上传家庭日志、密码或配对码。')
    privacy.write_text(policy)
    # Keep the LAN example consistent with the exported source. No home network hints in shared APKs.
    sample=APP/'src/cn/family/cinema/MacLibrary.java'
    sample.write_text(re.sub(r'例如 http://192\.168\.\d+\.10:8766','例如 http://192.168.50.10:8766',sample.read_text()))
    # Translate only user-visible Java string literals, preserving API keys and class names.
    for source in (APP/'src').rglob('*.java'):
        value=source.read_text()
        value=re.sub(r'"(?:[^"\\]|\\.)*"',lambda match:match.group().replace('Mac','电脑'),value)
        source.write_text(value)
    return APP
