# GitHub 发布准备

只从干净的源码导出目录建立仓库；不要在家庭开发工作目录运行 `git add .`。导出包不包含原仓库历史，SOURCE_MANIFEST.json 可核对文件内容。Source ZIP 与二进制应分别作为 Release 附件，不提交 DMG / ZIP / APK 到源码 Git。

1. 查看 LICENSE、README、第三方声明和安装指南；确认公开用户名与仓库名。初始化仓库后查看 `git status` 与暂存差异，确认无家庭数据。
2. 创建自己的 GitHub 仓库，设置描述和 MIT 许可，启用 Issues、Private vulnerability reporting、依赖安全提醒，默认分支禁止未经检查的直接修改。不要复制示例中的假地址作为远端。
3. 将干净源码推送到新仓库；工作流只有只读 contents 权限，不使用家庭凭据，不自动发布二进制。
4. 在 Mac / Windows 完成对应验收，更新验收说明中的日期与结果；当前 Windows 包必须标记“未完成实机验收”。未验证品牌继续标明未验证。
5. 发行标签与版本保持一致，不覆盖已经公开的同版本附件；修改已发布包应发布新版本。APK 使用同一安全保管的发行密钥。当前 beta10 私下测试包尚未在本流程公开发布。
6. 创建 GitHub Prerelease，附上 DMG、Windows ZIP、分享 APK、SHA-256 和源码 ZIP。不要上传 family-home.apk、旧家庭 APK、audits、build、backups 或个人日志。Release 正文说明未公证 / 未签名状态及验证边界。

本次准备工作不创建远端仓库、不推送、不启用公开下载。首次公开后可在 README 填入真实 Release 和问题反馈链接。
