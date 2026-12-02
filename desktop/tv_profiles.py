"""Brand assists installation; the selected OS, not the logo, determines APK support."""
BRANDS=['TCL','海信 / Vidda','小米 / Redmi','创维 / 酷开','索尼','长虹','康佳','海尔','飞利浦','夏普',
        '华为 / 荣耀','三星','LG','Android 电视盒子 / 投影仪','其他品牌','三星 / LG / 非 Android']
SYSTEMS=['Android / Google TV（Android 8 或以上）','未知，请先检查电视系统','VIDAA','Tizen','webOS','HarmonyOS / 其他非 Android']
ALIASES={'海信':'海信 / Vidda','创维':'创维 / 酷开','其他 Android TV':'Android 电视盒子 / 投影仪'}
def profile(brand,system=''):
    brand=ALIASES.get(brand,brand)
    if brand not in BRANDS:raise ValueError('请选择列表中的电视品牌')
    if not system:
        system=SYSTEMS[1]
    if system not in SYSTEMS:raise ValueError('请选择电视实际使用的系统')
    supported=system==SYSTEMS[0]
    return {'brand':brand,'system':system,'supported':supported,'minimumAndroid':8,
        'message':('可尝试安装 APK；需确认电视允许安装来源且 Android 版本 ≥ 8。品牌相同不代表所有机型已验证。' if supported else
                   '当前系统未确认支持 Android APK。请在电视关于页面核对；非 Android 系统可通过 HDMI 连接 Android 8+ 盒子使用。'),
        'capabilities':{'playback':'Android 系统解码器，按具体视频编码验证','remote':'方向键 / 确认 / 返回',
            'startup':'由电视后台启动权限决定，不保证直接替换原厂首页','wifi':'系统允许时重连；无权限时引导网络设置','brightness':'优先打开系统显示设置，不承诺直接控制背光'},
        'tested':'TCL 75Q10E 家庭版本已有真机使用记录；其他机型待用户验证'}

# Hints describe labels to look for, not an asserted menu path for every model.
BRAND_HINTS = {
    'TCL': '用遥控器打开设置，找“本机信息 / 关于”。TCL 的智能界面名称不是 Android 版本，请继续找 Android 版本号。安装文件通常从文件管理或安装包管理打开。',
    '海信 / Vidda': '先找设置中的“关于 / 系统信息”。此品牌不同地区、型号可能使用 Android 或 VIDAA；看到 VIDAA 时不要选 Android。',
    '小米 / Redmi': '先找设置中的“关于 / 设备信息”。界面品牌名称不等于 Android 版本；只有确认 Android 8 或以上后再继续。',
    '创维 / 酷开': '先找设置中的“关于本机 / 系统信息”。酷开界面名称不等于 Android 版本；同时确认电视允许安装 APK 文件。',
    '索尼': '先找设置中的“系统 / 设备偏好设置 → 关于”（不同型号菜单不同），查看 Android 版本。老款非 Android 电视不能直接安装本应用。',
    '三星': '先找“关于电视 / 产品信息”。如果系统是 Tizen，请选择 Tizen；本应用不能直接安装到 Tizen，可使用外接 Android 盒子。',
    'LG': '先找“关于本机 / 电视信息”。如果系统是 webOS，请选择 webOS；本应用不能直接安装到 webOS，可使用外接 Android 盒子。',
    '华为 / 荣耀': '先找设置中的“关于 / 系统信息”。看到 HarmonyOS 或无法确认 Android APK 支持时，不要直接选择 Android；可使用外接 Android 盒子。',
    'Android 电视盒子 / 投影仪': '应用安装在盒子或投影仪上；请查看它的系统和 IP，不是连接它的电视。电视用遥控器切换到盒子所在的 HDMI 输入。',
}

def guidance(brand, system=SYSTEMS[1]):
    info=profile(brand,system)
    hint=BRAND_HINTS.get(info['brand'],'用遥控器打开设置，找“关于 / 本机信息 / 系统信息”，查看系统名称和 Android 版本；找不到时先保留“未知”，按电视型号查原厂说明书。')
    if system==SYSTEMS[1]:
        state='尚未确认：先完成第 1 步，再选择系统；仅选品牌不能确认能否安装。'
    elif info['supported']:
        state='可继续尝试安装：仍需电视允许第三方 APK；不是此品牌所有型号都已通过测试。'
    else:
        state='这台设备的所选系统不能直接安装此 APK。可改用 Android 8+ 盒子；接好后选择盒子的品牌、系统和 IP。'
    steps=[
        '1. 认清系统｜'+hint,
        '2. 找到地址｜电脑与电视接同一个家庭路由器。在电视“网络 / 当前 Wi-Fi / 网络详情”查看 IP，例如 192.168.1.20。不要填写网关或 MAC 地址；电脑地址保持 auto。',
        '3. 安装应用｜保存片库后点“导出电视安装包”，拷到 U 盘并插入电视，用能显示 APK 的文件管理打开。按提示只允许此文件管理安装未知应用，完成后可关闭该权限。不需要开启 ADB 或进入工厂菜单。',
        '4. 配对选片｜打开电视上的酷酷影院，手机访问屏幕显示的地址，先用电视配对码创建家长账户；再到“电脑片源连接”填写电脑地址和电脑配对码。两个配对码不同。'
    ]
    if not info['supported']:
        steps[2]=steps[2].replace('3. 安装应用｜','3. 安装应用｜先确认 Android 支持或换用兼容盒子，再进行以下操作：')
        steps[3]=steps[3].replace('4. 配对选片｜','4. 配对选片｜在兼容设备完成安装后，')
    troubleshooting='找不到 APK：确认已复制 .apk 文件，且使用文件管理而非照片/视频播放器。提示应用未安装：保留旧应用，核对 Android 版本、剩余空间与签名来源。电视无法连接：先打开影院并检查双方 Wi-Fi，不能只凭 ping 判断。厂商明确禁止安装时请使用支持 APK 的盒子，不反复改 IP。'
    return {'status':state,'steps':steps,'troubleshooting':troubleshooting,
            'text':'\n\n'.join([state,*steps,'遇到问题｜'+troubleshooting])}

def catalog():
    return {'brands':BRANDS[:-1],'systems':SYSTEMS,
            'guides':{b:{s:guidance(b,s) for s in SYSTEMS} for b in BRANDS[:-1]}}
