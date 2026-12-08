import AppKit

final class FlippedDocument: NSView { override var isFlipped: Bool { true } }

final class Installer: NSObject, NSApplicationDelegate {
    var window: NSWindow!
    let root = NSTextField(string: "")
    let tv = NSTextField(string: "")
    let computer = NSTextField(string: "auto")
    let ffmpeg = NSTextField(string: "")
    let brand = NSPopUpButton()
    let tvSystem = NSPopUpButton()
    let result = NSTextView()
    let guide = NSTextView()
    var guides: [String:[String:[String:Any]]] = [:]
    var status: [String:Any] = [:]
    var busy = false
    let ink = NSColor(calibratedRed: 0.10, green: 0.25, blue: 0.22, alpha: 1)
    var resources: URL { Bundle.main.resourceURL! }
    func label(_ text: String, _ size: CGFloat = 14, bold: Bool = false) -> NSTextField {
        let v = NSTextField(wrappingLabelWithString: text)
        v.font = bold ? .boldSystemFont(ofSize: size) : .systemFont(ofSize: size)
        v.textColor = ink
        return v
    }
    func button(_ title: String, _ action: Selector) -> NSButton {
        let b = NSButton(title: title, target: self, action: action)
        b.bezelStyle = .rounded; b.controlSize = .large
        return b
    }
    func row(_ items: [NSView]) -> NSStackView {
        let r = NSStackView(views: items); r.orientation = .horizontal; r.spacing = 10; r.alignment = .centerY
        return r
    }
    func field(_ title: String, _ v: NSView, action: NSButton? = nil) -> NSView {
        let l = label(title, 14, bold: true); l.widthAnchor.constraint(equalToConstant: 106).isActive = true
        if let input = v as? NSTextField { input.font = .systemFont(ofSize: 14); input.isEditable = true; input.widthAnchor.constraint(greaterThanOrEqualToConstant: 380).isActive = true }
        var views: [NSView] = [l,v]; if let a = action { views.append(a) }
        return row(views)
    }
    func applicationDidFinishLaunching(_ notification: Notification) {
        // This wizard has a fixed light palette. Keep native controls in the
        // same appearance when the host Mac uses Dark Mode.
        NSApp.appearance = NSAppearance(named: .aqua)
        NSApp.setActivationPolicy(.regular)
        let menu = NSMenu(); let item = NSMenuItem(); menu.addItem(item)
        let sub = NSMenu(); sub.addItem(withTitle: "退出部署助手", action: #selector(NSApplication.terminate(_:)), keyEquivalent: "q"); item.submenu = sub; NSApp.mainMenu = menu
        window = NSWindow(contentRect: NSRect(x: 0,y: 0,width: 900,height: 760), styleMask: [.titled,.closable,.miniaturizable,.resizable], backing: .buffered, defer: false)
        window.title = "酷酷影院 · 家庭部署助手 1.2.0 beta1"
        window.minSize = NSSize(width: 820,height: 700)
        window.appearance = NSAppearance(named: .aqua)
        window.backgroundColor = NSColor(calibratedRed: 0.96,green: 0.97,blue: 0.93,alpha: 1)
        let main = NSStackView(); main.orientation = .vertical; main.alignment = .leading; main.spacing = 13
        main.translatesAutoresizingMaskIntoConstraints = false
        let viewport = NSScrollView(); viewport.hasVerticalScroller = true; viewport.drawsBackground = false
        viewport.translatesAutoresizingMaskIntoConstraints = false; window.contentView!.addSubview(viewport)
        let document = FlippedDocument(); document.translatesAutoresizingMaskIntoConstraints = false; viewport.documentView = document; document.addSubview(main)
        NSLayoutConstraint.activate([viewport.leadingAnchor.constraint(equalTo: window.contentView!.leadingAnchor),viewport.trailingAnchor.constraint(equalTo: window.contentView!.trailingAnchor),viewport.topAnchor.constraint(equalTo: window.contentView!.topAnchor),viewport.bottomAnchor.constraint(equalTo: window.contentView!.bottomAnchor),document.widthAnchor.constraint(equalTo: viewport.contentView.widthAnchor),main.leadingAnchor.constraint(equalTo: document.leadingAnchor,constant: 28),main.trailingAnchor.constraint(equalTo: document.trailingAnchor,constant: -28),main.topAnchor.constraint(equalTo: document.topAnchor,constant: 22),main.bottomAnchor.constraint(equalTo: document.bottomAnchor,constant: -22)])
        main.addArrangedSubview(label("让好故事，在家里安家。",27,bold: true))
        main.addArrangedSubview(label("① 配置这台 Mac  →  ② 在电视安装 APK  →  ③ 家长配对与选片",15))
        main.addArrangedSubview(label("适用于 Apple 芯片 Mac 与可安装 APK 的 Android 电视 / 盒子。请先把此应用拖入“应用程序”。安装后片库随 Mac 用户登录启动；电影文件只读。",13))
        if let data = try? Data(contentsOf: resources.appendingPathComponent("tv-profiles.json")), let profiles = (try? JSONSerialization.jsonObject(with: data)) as? [String:Any] {
            guides = profiles["guides"] as? [String:[String:[String:Any]]] ?? [:]
            brand.addItems(withTitles: profiles["brands"] as? [String] ?? [])
            tvSystem.addItems(withTitles: profiles["systems"] as? [String] ?? [])
        }
        tvSystem.selectItem(at: 1)
        brand.target = self; brand.action = #selector(brandChanged)
        tvSystem.target = self; tvSystem.action = #selector(systemChanged)
        root.placeholderString = "选择专用电影文件夹（不要选择整个文稿目录）"
        tv.placeholderString = "电视当前 IP，例如 192.168.1.20（可稍后填写）"
        computer.placeholderString = "auto 自动检测，或这台 Mac 的局域网 IP"
        ffmpeg.placeholderString = "可选：未安装时仍可选片和播放，自动截图 / 预览不可用"
        main.addArrangedSubview(field("电视品牌", brand))
        main.addArrangedSubview(field("电视系统", tvSystem))
        main.addArrangedSubview(label("跟着做 · 当前电视安装指引（可向下滚动）",14,bold: true))
        let guideScroll = NSScrollView(); guideScroll.hasVerticalScroller = true; guideScroll.borderType = .bezelBorder
        guide.isEditable = false; guide.isSelectable = true; guide.font = .systemFont(ofSize: 14); guide.textColor = ink
        guide.textContainerInset = NSSize(width: 12,height: 10); guide.isVerticallyResizable = true; guide.isHorizontallyResizable = false
        guide.autoresizingMask = [.width]; guide.textContainer?.widthTracksTextView = true
        guideScroll.documentView = guide; main.addArrangedSubview(guideScroll)
        guideScroll.widthAnchor.constraint(equalTo: main.widthAnchor).isActive = true; guideScroll.heightAnchor.constraint(equalToConstant: 230).isActive = true
        systemChanged()
        main.addArrangedSubview(field("电视 IP", tv, action: button("检查电视",#selector(checkTV))))
        main.addArrangedSubview(field("电脑 IP", computer))
        main.addArrangedSubview(field("电影文件夹", root, action: button("选择…",#selector(chooseRoot))))
        main.addArrangedSubview(field("电脑 FFmpeg", ffmpeg, action: button("选择…",#selector(chooseFFmpeg))))
        main.addArrangedSubview(row([button("自动检测并填写",#selector(detectFFmpeg)),button("下载与安装说明",#selector(downloadFFmpeg))]))
        main.addArrangedSubview(label("FFmpeg 仅安装在保存影片的这台电脑，不装在电视。检测填入路径后，请点“保存并启动片库”生效。",12))
        main.addArrangedSubview(label("电脑 IP 只用于连接配置，不修改网络设置。保留 auto 可适应 DHCP；电视与 Mac 首次配对后自动发现地址变化。FFmpeg 是可选本机媒体工具，需自行安装。",12))
        main.addArrangedSubview(row([button("① 保存并启动片库",#selector(install)),button("② 导出电视安装包",#selector(exportAPK)),button("③ 打开家长端",#selector(openParent))]))
        main.addArrangedSubview(row([button("查看完整教程",#selector(openGuide)),button("Face ID 首次配置",#selector(openHTTPS)),button("刷新状态",#selector(refresh)),button("检查组件",#selector(selfTest)),button("重新生成配对码",#selector(pairCode))]))
        let scroll = NSScrollView(); scroll.hasVerticalScroller = true; scroll.borderType = .bezelBorder
        result.isEditable = false; result.isSelectable = true; result.font = .systemFont(ofSize: 14); result.textColor = ink; result.textContainerInset = NSSize(width: 12,height: 10); result.isVerticallyResizable = true; result.isHorizontallyResizable = false; result.autoresizingMask = [.width]; result.textContainer?.widthTracksTextView = true
        scroll.documentView = result; main.addArrangedSubview(scroll)
        scroll.widthAnchor.constraint(equalTo: main.widthAnchor).isActive = true; scroll.heightAnchor.constraint(equalToConstant: 180).isActive = true
        main.addArrangedSubview(row([button("启动服务",#selector(start)),button("停止服务",#selector(stop)),button("移除自动启动",#selector(uninstall)),button("打开数据目录",#selector(openData))]))
        main.addArrangedSubview(label("家庭局域网测试版 · 不含电影、私有启动兼容入口或家庭凭据 · 无需管理员密码 · 分享时只发送原始 DMG",11))
        window.center(); window.makeKeyAndOrderFront(nil); NSApp.activate(ignoringOtherApps: true)
        run(["status"],prefill: true)
    }
    func show(_ text: String) { result.string = text }
    func run(_ args: [String], prefill: Bool = false, openAddress: Bool = false) {
        if busy { show("操作正在进行，请稍候…"); return }
        busy = true; show("正在检查和处理，请稍候…")
        let executable = resources.appendingPathComponent("engine/kuku-service")
        DispatchQueue.global(qos: .userInitiated).async {
            let p = Process(); p.executableURL = executable; p.arguments = args
            let output = Pipe(); let errors = Pipe(); p.standardOutput = output; p.standardError = errors
            var value: [String:Any] = [:]
            do { try p.run(); let data = output.fileHandleForReading.readDataToEndOfFile(); p.waitUntilExit()
                value = (try JSONSerialization.jsonObject(with: data)) as? [String:Any] ?? [:]
            } catch { value = ["ok":false,"error":"部署助手未能运行：\(error.localizedDescription)"] }
            let answer = value
            DispatchQueue.main.async { self.busy = false
                if answer["ok"] as? Bool != true { self.show(answer["error"] as? String ?? "操作未完成，请查看数据目录中的服务日志。"); return }
                if let path = answer["ffmpegPath"] as? String, !path.isEmpty { self.ffmpeg.stringValue = path }
                if let message = answer["message"] as? String { self.show(message); if openAddress, let s = answer["address"] as? String, let u = URL(string:s) { NSWorkspace.shared.open(u) }; return }
                self.status = answer
                if prefill, let s = answer["settings"] as? [String:Any] {
                    self.root.stringValue = s["root"] as? String ?? ""; self.tv.stringValue = s["tv"] as? String ?? ""
                    self.computer.stringValue = s["computer"] as? String ?? "auto"; self.ffmpeg.stringValue = s["ffmpeg"] as? String ?? ""
                    self.brand.selectItem(withTitle: s["brand"] as? String ?? "TCL")
                    self.tvSystem.selectItem(withTitle: s["system"] as? String ?? "未知，请先检查电视系统")
                    self.systemChanged()
                }
                let running = answer["running"] as? Bool == true
                var lines = [running ? "● 片库服务正在运行" : "○ 片库服务未运行 / 尚未配置", "电脑片库地址：\(answer["address"] as? String ?? "未检测到网络")"]
                if let code = answer["pairCode"] as? String, !code.isEmpty { lines.append("电脑配对码：\(code)（24 小时内有效，仅可使用一次）") }
                lines.append("电视家长端：\(answer["tvAddress"] as? String ?? "")")
                lines.append("首次操作：在电视打开酷酷影院，按电视配对码设置家长密码；再在影院设置的电脑片源连接中填写以上电脑地址和电脑配对码，添加允许观看的节目。")
                self.show(lines.joined(separator: "\n\n"))
            }
        }
    }
    @objc func chooseRoot() { let p=NSOpenPanel();p.canChooseDirectories=true;p.canChooseFiles=false;p.prompt="选择电影文件夹";if p.runModal() == .OK,let u=p.url {root.stringValue=u.path} }
    @objc func detectFFmpeg() { run(["detect-ffmpeg","--ffmpeg",ffmpeg.stringValue]) }
    @objc func downloadFFmpeg() { NSWorkspace.shared.open(resources.appendingPathComponent("FFmpeg安装帮助.html")) }
    @objc func chooseFFmpeg() { let p=NSOpenPanel();p.canChooseDirectories=false;p.canChooseFiles=true;p.prompt="选择 FFmpeg";if p.runModal() == .OK,let u=p.url {ffmpeg.stringValue=u.path} }
    @objc func brandChanged() {
        tvSystem.selectItem(at: 1)
        systemChanged()
    }
    @objc func systemChanged() {
        guide.string = guides[brand.titleOfSelectedItem ?? ""]?[tvSystem.titleOfSelectedItem ?? ""]?["text"] as? String ?? "请先查看完整教程并确认电视系统。"
        guide.scrollRangeToVisible(NSRange(location: 0,length: 0))
    }
    @objc func install() { run(["configure","--root",root.stringValue,"--tv",tv.stringValue,"--computer",computer.stringValue,"--brand",brand.titleOfSelectedItem ?? "其他品牌","--system",tvSystem.titleOfSelectedItem ?? "未知，请先检查电视系统","--ffmpeg",ffmpeg.stringValue]) }
    @objc func checkTV() { run(["check-tv","--tv",tv.stringValue]) }
    @objc func selfTest() { run(["self-test"]) }
    @objc func refresh() { run(["status"]) }
    @objc func start() { run(["start"]) }
    @objc func stop() { run(["stop"]) }
    @objc func pairCode() { run(["pair-code"]) }
    @objc func uninstall() { let a=NSAlert();a.messageText="移除片库自动启动？";a.informativeText="停止并移除本助手的后台服务。电影、密码和配置备份会保留；其他服务不受影响。";a.addButton(withTitle:"移除");a.addButton(withTitle:"取消");if a.runModal() == .alertFirstButtonReturn {run(["uninstall"])} }
    @objc func openGuide() { NSWorkspace.shared.open(resources.appendingPathComponent("跨平台安装教程.html")) }
    @objc func openData() { if let s=status["dataFolder"] as? String {NSWorkspace.shared.open(URL(fileURLWithPath:s))} }
    @objc func openParent() { if let address=status["tvAddress"] as? String,let u=URL(string:address),!address.isEmpty {NSWorkspace.shared.open(u)} else if !tv.stringValue.isEmpty {run(["check-tv","--tv",tv.stringValue],openAddress: true)} else {show("请先填写并保存电视 IP；完成电脑与电视配对后，会自动寻找电视。")} }
    @objc func openHTTPS() { if let s=status["httpsSetup"] as? String,let u=URL(string:s),!s.isEmpty {NSWorkspace.shared.open(u)} else {show("请先启动片库服务并连接家庭 Wi-Fi。Face ID 需在 iPhone Safari 按教程安装本家庭证书。")} }
    @objc func exportAPK() { let p=NSSavePanel();p.nameFieldStringValue="酷酷影院-1.2.0beta4-share.apk";p.title="保存电视安装包到 U 盘或文件夹";if p.runModal() == .OK,let target=p.url {do {let data = try Data(contentsOf:resources.appendingPathComponent("酷酷影院-1.2.0beta4-share.apk"));try data.write(to:target,options:.atomic);show("安装包已导出。将 U 盘插入电视，在文件管理 / 安装包管理中选择 APK 安装；然后打开酷酷影院。\n\n不同品牌的菜单位置请查看完整教程。")}catch{show("导出失败：\(error.localizedDescription)")}} }
    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { true }
}
let app=NSApplication.shared
let delegate=Installer();app.delegate=delegate;app.run()
