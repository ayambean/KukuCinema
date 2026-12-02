$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
[System.Windows.Forms.Application]::EnableVisualStyles()
$base = Split-Path -Parent $PSScriptRoot
$python = Join-Path $base 'runtime\python.exe'
# Install only packaged files into this user's Programs folder. No service starts here.
$bootstrap = New-Object System.Diagnostics.ProcessStartInfo
$bootstrap.FileName = $python
$bootstrap.Arguments = '"' + (Join-Path $PSScriptRoot 'windows_install.py') + '"'
$bootstrap.UseShellExecute = $false; $bootstrap.CreateNoWindow = $true
$bootstrap.RedirectStandardOutput = $true; $bootstrap.RedirectStandardError = $true
$bootstrap.StandardOutputEncoding = [Text.Encoding]::UTF8
$p = [Diagnostics.Process]::Start($bootstrap)
$text = $p.StandardOutput.ReadToEnd(); $p.WaitForExit()
try { $installed = $text | ConvertFrom-Json; if (-not $installed.ok) { throw $installed.error } }
catch { [Windows.Forms.MessageBox]::Show("安装未完成：$_`n请完整解压 ZIP 后重试。") | Out-Null; exit 1 }
if ([IO.Path]::GetFullPath($base) -ne [IO.Path]::GetFullPath($installed.path)) {
    $target = Join-Path $installed.path 'desktop\WindowsSetup.ps1'
    Start-Process powershell.exe -ArgumentList ('-NoProfile -STA -ExecutionPolicy Bypass -File "' + $target + '"')
    exit
}
# Current-user Start menu shortcut. ExecutionPolicy is process-only, never changed globally.
$shortcutPath = Join-Path ([Environment]::GetFolderPath('Programs')) '酷酷影院部署助手.lnk'
$shell = New-Object -ComObject WScript.Shell
$shortcut = $shell.CreateShortcut($shortcutPath)
$shortcut.TargetPath = Join-Path $PSHOME 'powershell.exe'
$shortcut.Arguments = '-NoProfile -STA -ExecutionPolicy Bypass -File "' + $PSCommandPath + '"'
$shortcut.WorkingDirectory = $base; $shortcut.Save()

$form = New-Object Windows.Forms.Form
$form.Text = '酷酷影院 · Windows 部署助手 1.2.0 beta1'
$form.Size = New-Object Drawing.Size(930,800); $form.MinimumSize = New-Object Drawing.Size(760,620)
$form.StartPosition = 'CenterScreen'; $form.AutoScaleMode = 'Dpi'
$form.BackColor = [Drawing.Color]::FromArgb(242,246,237)
$form.Font = New-Object Drawing.Font('Microsoft YaHei UI',10)
$panel = New-Object Windows.Forms.FlowLayoutPanel
$panel.Dock = 'Fill'; $panel.AutoScroll = $true; $panel.FlowDirection = 'TopDown'; $panel.WrapContents = $false
$panel.Padding = New-Object Windows.Forms.Padding(22); $form.Controls.Add($panel)
function Label($text,$height=40) { $l=New-Object Windows.Forms.Label; $l.Text=$text; $l.Size=New-Object Drawing.Size(840,$height); $l.ForeColor=[Drawing.Color]::FromArgb(30,70,60); $panel.Controls.Add($l); return $l }
$null=Label '让好故事，在家里安家。' 45
$null=Label '① 配置电脑片库 → ② 导出并安装电视 APK → ③ 家长配对与选片' 35
$null=Label 'Windows 10 / 11 x64 测试版 · 当前用户登录后启动 · 不修改影片 · 需要 Windows 真机验收' 40
$profiles = Get-Content -Raw -Encoding UTF8 (Join-Path $base 'tv-profiles.json') | ConvertFrom-Json
$fields = @{}
function Field($key,$title,$choices=$null,$browse=$false) {
    $row=New-Object Windows.Forms.FlowLayoutPanel; $row.Size=New-Object Drawing.Size(840,42)
    $l=New-Object Windows.Forms.Label; $l.Text=$title; $l.Width=115; $l.Padding=New-Object Windows.Forms.Padding(0,7,0,0); $row.Controls.Add($l)
    if ($null -ne $choices) { $control=New-Object Windows.Forms.ComboBox; $control.DropDownStyle='DropDownList'; foreach($c in $choices){$null=$control.Items.Add([string]$c)}; $control.SelectedIndex=0 }
    else { $control=New-Object Windows.Forms.TextBox }
    $control.Width=590; $row.Controls.Add($control); $fields[$key]=$control
    if($browse){$b=New-Object Windows.Forms.Button; $b.Text='选择…'; $b.Width=100
        $b.Add_Click({ if($key -eq 'root'){ $d=New-Object Windows.Forms.FolderBrowserDialog; if($d.ShowDialog() -eq 'OK'){$control.Text=$d.SelectedPath} }
            else { $d=New-Object Windows.Forms.OpenFileDialog; $d.Filter='FFmpeg|ffmpeg.exe'; if($d.ShowDialog() -eq 'OK'){$control.Text=$d.FileName} } }.GetNewClosure()); $row.Controls.Add($b)}
    $panel.Controls.Add($row)
}
Field 'brand' '电视品牌' $profiles.brands
Field 'system' '电视实际系统' $profiles.systems
$fields['system'].SelectedIndex=1
$null=Label '跟着做 · 当前电视安装指引（可向下滚动）' 30
$guide=New-Object Windows.Forms.TextBox; $guide.Multiline=$true; $guide.ReadOnly=$true; $guide.ScrollBars='Vertical'; $guide.Size=New-Object Drawing.Size(840,230)
$guide.BackColor=[Drawing.Color]::White; $guide.ForeColor=[Drawing.Color]::FromArgb(30,70,60); $panel.Controls.Add($guide)
function Update-Guide {
    $brandGuide=$profiles.guides.PSObject.Properties[$fields['brand'].Text].Value
    $selectedGuide=$brandGuide.PSObject.Properties[$fields['system'].Text].Value
    $guide.Text=([string]$selectedGuide.text).Replace("`n","`r`n")
    $guide.SelectionStart=0; $guide.SelectionLength=0; $guide.ScrollToCaret()
}
$fields['brand'].Add_SelectedIndexChanged({$fields['system'].SelectedIndex=1; Update-Guide})
$fields['system'].Add_SelectedIndexChanged({Update-Guide})
Update-Guide

Field 'tv' '电视 IPv4'
Field 'computer' '电脑 IPv4'; $fields['computer'].Text='auto'
Field 'root' '电影文件夹' $null $true
Field 'ffmpeg' '电脑 FFmpeg' $null $true
$null=Label '电脑地址保留 auto 可适应 DHCP。FFmpeg 用于时长、截图和预览，需另行安装；不安装也可选片播放。' 44
$result=New-Object Windows.Forms.TextBox; $result.Multiline=$true; $result.ReadOnly=$true; $result.ScrollBars='Vertical'; $result.Size=New-Object Drawing.Size(840,190)
$script:process=$null; $script:state=$null; $script:nextOpen=''; $script:prefill=$false
$timer=New-Object Windows.Forms.Timer; $timer.Interval=150
function Request($action,$includeFields=$false,$open='',$prefill=$false) {
    if($null -ne $script:process){return}
    $request=@{action=$action}; if($includeFields){foreach($k in $fields.Keys){$request[$k]=$fields[$k].Text}}
    $info=New-Object Diagnostics.ProcessStartInfo; $info.FileName=$python
    $info.Arguments='"'+(Join-Path $PSScriptRoot 'windows_bridge.py')+'"'
    $info.UseShellExecute=$false; $info.CreateNoWindow=$true; $info.RedirectStandardInput=$true; $info.RedirectStandardOutput=$true; $info.RedirectStandardError=$true
    $info.StandardOutputEncoding=[Text.Encoding]::UTF8; $info.StandardErrorEncoding=[Text.Encoding]::UTF8
    $script:process=[Diagnostics.Process]::Start($info)
    $bytes=[Text.Encoding]::UTF8.GetBytes(($request | ConvertTo-Json -Compress)+"`n"); $script:process.StandardInput.BaseStream.Write($bytes,0,$bytes.Length); $script:process.StandardInput.BaseStream.Flush(); $script:process.StandardInput.Close()
    $script:nextOpen=$open; $script:prefill=$prefill; $result.Text='正在检查和处理，请稍候…'; $timer.Start()
}
$timer.Add_Tick({
    if($null -eq $script:process -or -not $script:process.HasExited){return}
    $timer.Stop(); $raw=$script:process.StandardOutput.ReadToEnd(); $errors=$script:process.StandardError.ReadToEnd(); $script:process.Dispose(); $script:process=$null
    try {
        $answer=$raw | ConvertFrom-Json; if(-not $answer.ok){throw $answer.error}
        if($answer.ffmpegPath){$fields['ffmpeg'].Text=[string]$answer.ffmpegPath}
        if($answer.settings){$script:state=$answer
            if($script:prefill){foreach($k in @('brand','system','tv','computer','root','ffmpeg')){$v=$answer.settings.$k;if($v){$fields[$k].Text=[string]$v}}}
            $result.Text="片库运行中：$($answer.running)`r`n电脑片库地址：$($answer.address)`r`n电脑配对码：$($answer.pairCode)`r`n电视家长端：$($answer.tvAddress)`r`nFace ID 配置：$($answer.httpsSetup)`r`n`r`n请在电视家长端的电脑片源连接中填入电脑地址和配对码。"
        } elseif($answer.message){$result.Text=$answer.message} else {$script:state=$answer; $result.Text='尚未配置，请填写上面的信息，保存并启动。'}
        if($script:nextOpen){$url=$answer.($script:nextOpen);if($url -and $url -match '^http://[a-zA-Z0-9.:-]+/'){Start-Process $url}else{$result.AppendText("`r`n尚未找到入口，请先配置并让电视打开影院。")}}
    } catch {$result.Text="操作未完成：$_`r`n$errors"}
})
function Buttons($items) {
    $row=New-Object Windows.Forms.FlowLayoutPanel; $row.Size=New-Object Drawing.Size(840,45)
    foreach($item in $items){$b=New-Object Windows.Forms.Button; $b.Text=$item[0]; $b.AutoSize=$true; $b.Height=35; $b.Add_Click($item[1]); $row.Controls.Add($b)}
    $panel.Controls.Add($row)
}
Buttons @(@('自动检测并填写 FFmpeg',{Request 'detect-ffmpeg' $true}),@('下载与安装说明',{Start-Process (Join-Path $base 'FFmpeg安装帮助.html')}))
$null=Label 'FFmpeg 安装在这台电脑，不装在电视。检测成功后点“保存并启动”，才会应用新路径。' 40
Buttons @(@('① 保存并启动',{Request 'configure' $true}),@('② 导出电视 APK',{
    $d=New-Object Windows.Forms.SaveFileDialog;$d.Filter='Android 安装包|*.apk';$d.FileName='酷酷影院-1.2.0beta1-share.apk'
    if($d.ShowDialog() -eq 'OK'){Copy-Item -LiteralPath (Join-Path $base '酷酷影院-1.2.0beta1-share.apk') -Destination $d.FileName -Force}
}),@('③ 打开家长端',{Request 'status' $false 'tvAddress'}),@('检查电视',{Request 'check-tv' $true 'address'}))
Buttons @(@('完整教程',{Start-Process (Join-Path $base '跨平台安装教程.html')}),@('Face ID 配置',{Request 'status' $false 'httpsSetup'}),@('刷新状态',{Request 'status'}),@('检查组件',{Request 'self-test'}),@('重新配对码',{Request 'pair-code'}))
$panel.Controls.Add($result)
Buttons @(@('启动服务',{Request 'start'}),@('停止服务',{Request 'stop'}),@('移除自动启动',{Request 'uninstall'}),@('打开数据目录',{ $d=Join-Path $env:LOCALAPPDATA 'KukuCinema';if(Test-Path $d){Start-Process explorer.exe -ArgumentList ('"'+$d+'"')} }))
$null=Label '首次允许防火墙访问时仅勾选“专用网络”。关闭窗口后片库继续运行；电脑睡眠 / 关机时片库不可用。' 42
$null=Label '电视功能取决于系统权限：非 Android 电视请连接 Android 8+ 盒子；不自动替换原厂桌面。' 40
$form.Add_Shown({Request 'status' $false '' $true})
$form.Add_FormClosing({param($sender,$eventArgs) if($null -ne $script:process){$eventArgs.Cancel=$true;$result.AppendText("`r`n操作正在进行，完成后再关闭窗口。")}})
[Windows.Forms.Application]::Run($form)
