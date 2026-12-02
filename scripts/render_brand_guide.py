#!/usr/bin/env python3
"""Refresh the offline guide from the same hints as the native installers."""
from pathlib import Path
import html,sys
root=Path(__file__).resolve().parents[1];sys.path.insert(0,str(root/'desktop'))
from tv_profiles import BRANDS,guidance
p=root/'desktop/跨平台安装教程.html';s=p.read_text()
start=s.index('<!-- BEGIN BRAND GUIDE -->');end=s.index('<!-- END BRAND GUIDE -->')+len('<!-- END BRAND GUIDE -->')
section='<section id="beginner-brands"><h2>跟着做：先选品牌，再确认系统</h2><p>品牌是电视机上的商标，系统是“设置 → 关于”里的软件信息。下列菜单词是查找提示，不是每款电视都完全一致；找不到时按型号查询原厂说明书，不进入工厂菜单。</p>'
for b in BRANDS[:-1]:
 g=guidance(b);section+='<details><summary>'+html.escape(b)+' · 点击查看步骤</summary><p>'+html.escape(g['status'])+'</p><ol>'+''.join('<li>'+html.escape(x[3:])+'</li>' for x in g['steps'])+'</ol><p>'+html.escape(g['troubleshooting'])+'</p></details>'
section+='</section>'
p.write_text(s[:start]+'<!-- BEGIN BRAND GUIDE -->'+section+'<!-- END BRAND GUIDE -->'+s[end:])
