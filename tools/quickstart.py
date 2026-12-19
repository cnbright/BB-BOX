"""Make the optional Chinese pocket guide (reportlab and fonttools)."""
from pathlib import Path
import hashlib
import sys
from fontTools.ttLib import TTFont as Font
from fontTools import subset
from fontTools.varLib.instancer import instantiateVariableFont
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfgen import canvas
from reportlab.lib.colors import HexColor

root = Path(__file__).resolve().parents[1]
images = root/"docs/screens"
temp = root/"tmp/pdfs"
out = root/"output/pdf"
temp.mkdir(parents=True,exist_ok=True)
out.mkdir(parents=True,exist_ok=True)
font_file = Path(sys.argv[1]) if len(sys.argv)>1 else Path("C:/Windows/Fonts/NotoSansSC-VF.ttf")
source = Path(__file__).read_text(encoding="utf-8")
text = ''.join(sorted(set(source))) + '0123456789'
for name,weight in [('Book',420),('Bold',710)]:
    cached = temp/(name+hashlib.sha1(text.encode()).hexdigest()[:8]+'.ttf')
    if not cached.exists():
        fnt = Font(font_file)
        keep = subset.Subsetter()
        keep.populate(text=text)
        keep.subset(fnt)
        instantiateVariableFont(fnt,{"wght":weight},inplace=True)
        fnt['name'].setName("NotoSansSC-"+name,6,3,1,0x409)
        fnt.save(cached)
    pdfmetrics.registerFont(TTFont(name,str(cached)))

W,H=432,812
pdf=canvas.Canvas(str(out/"BB-BOX-quickstart.pdf"),pagesize=(W,H),pageCompression=1)
pdf.setTitle("BB-BOX · 手机使用指南")
pdf.setAuthor("BB-BOX")
dark="#050D21"
white="#F8FBFF"
muted="#B6C7DE"
mint="#7FE8FF"
gold="#F7C78F"
stroke="#273F62"

def txt(x,top,value,size=14,col=white,b=False,right=False,limit=None):
    face='Bold' if b else 'Book'
    length=pdfmetrics.stringWidth(value,face,size)
    a=x-length if right else x
    if a<0 or a+length>W-15 or (limit and length>limit):
        raise ValueError((value,a,length,limit))
    pdf.setFillColor(HexColor(col))
    pdf.setFont(face,size)
    pdf.drawString(a,H-top,value)
    return length

def line(top,start=24,end=W-24):
    pdf.setStrokeColor(HexColor(stroke))
    pdf.setLineWidth(.75)
    pdf.line(start,H-top,end,H-top)

def image(name,x,top,w,h):
    pdf.drawImage(str(images/name),x,H-top-h,width=w,height=h,preserveAspectRatio=True)

def page(num,title,desc):
    pdf.bookmarkPage("p"+str(num))
    pdf.addOutlineEntry(title,"p"+str(num))
    pdf.setFillColor(HexColor(dark))
    pdf.rect(0,0,W,H,fill=1,stroke=0)
    txt(24,35,"BB-BOX",17,mint,True)
    txt(108,35,"手机使用指南",14,white,True)
    txt(408,35,f"0{num}   /   05",12,muted,True,True)
    line(50)
    txt(24,91,title,26,white,True)
    txt(24,119,desc,14,muted)
    line(761)
    txt(24,789,"BB-BOX 1.2.2",11,muted,True)
    txt(408,789,"Galaxy S25 Ultra  /  雷鸟 GT",11,muted,False,True)

def section(top,index,head,body):
    txt(24,top,index,16,mint,True)
    txt(61,top,head,17,white,True)
    for j,s in enumerate(body):
        txt(61,top+26+22*j,s,14,muted)

def link(x,y,title,url):
    w=txt(x,y,title,12,mint,True)
    pdf.linkURL(url,(x,H-y-4,x+w,H-y+15),relative=0,thickness=0)

page(1,"眼镜看电影，手机当触控板","在动态深海首页切换 2D 和 3D，确认眼镜输出。")
image("abyss-start.png",24,142,384,216)
section(401,"01","在手机端打开应用",[
    "安装 BB-BOX-1.2.2.apk，打开 BB-BOX。",
    "使用支持视频输出的 USB-C 线直连雷鸟 GT。"])
section(497,"02","确认两块屏幕各自显示",[
    "眼镜显示上图的影院首页，手机显示触控板。",
    "若看到 DeX 桌面，请按第 5 页的提示切换。"])
section(594,"03","在首页切换 2D 和 3D",[
    "将 GT 切到 3D。若应用仍显示「单画面」，",
    "在手机遥控器或眼镜首页点「切到 3D」。",
    "GT 回到 2D 后若仍见两幅画面，点「切到 2D」。"])
link(61,715,"雷鸟 GT 官方说明", "https://www.rayneo.com/pages/support-rayneo-gt-series-ar-glasses")
link(214,715,"查看眼镜按键图", "https://manuals.plus/m/8ba8c8213810cd54750e5862dad3334954be38b5d4da4beb79115a9774a3aea2.pdf#page=8")
pdf.showPage()

page(2,"选片和控制播放","初次添加来源时在手机上操作，之后可在眼镜中选片。")
image("abyss-phone.png",24,144,162,351)
for y,title,body in [
    (169,"单指移动，轻触确认",["像用笔记本触控板一样，","轻触即可选中指针下的项目。"]),
    (259,"双指翻动列表",["上下滑动可滚动文件。","长按触控板返回上一级。"]),
    (349,"播放和跳转",["中间键暂停或继续，两侧跳 10 秒。","跳转时眼镜不弹出菜单。"]),
    (439,"音轨、字幕与倍速",["播放中点手机上方片名。","点月亮可调暗手机屏幕。"])]:
    txt(204,y,title,15.5,mint,True)
    for j,s in enumerate(body): txt(204,y+23+20*j,s,13.2,muted,limit=204)
line(522)
txt(24,557,"手机本地",17,white,True)
txt(24,584,"点「本地视频」打开单个视频，或添加并授权文件夹。",14,muted)
txt(24,634,"局域网共享",17,white,True)
txt(24,662,"手机和电脑或 NAS 连入同一网络，开启 SMB2 或 SMB3。",13.5,muted)
txt(24,692,"点「局域网」，自动查找设备",16,mint,True)
txt(24,720,"找到后直接选设备。下一页介绍登录和共享文件夹。",13.5,muted)
pdf.showPage()

page(3,"找到局域网里的影片","在手机或眼镜里选设备，账号和密码只在手机上填。")
image("discovery-phone.png",24,139,160,347)
for y,title,body in [
    (166,"01   选择设备",["进入「局域网」后查找约 10 秒。","确认名称和地址属于家里的","设备，再点「连接」。"]),
    (275,"02   在手机上登录",["输入用户名和密码，点","「登录并查看共享」。服务器","允许时也可勾选「匿名访问」。"]),
    (384,"03   选择共享文件夹",["点选共享即可浏览影片。","下次在「已保存的共享」中","直接打开。密码默认不保存。"])]:
    txt(202,y,title,15.5,mint,True)
    for j,s in enumerate(body): txt(202,y+23+20*j,s,13.2,muted,limit=208)
line(500)
txt(24,534,"没发现设备时",17,white,True)
txt(24,562,"检查同一 Wi-Fi 下设备能否互访，在 NAS 上启用",14,muted)
txt(24,586,"Bonjour 或网络发现，点「重新扫描」。WSD 电脑",14,muted)
txt(24,610,"还需开启文件共享。未发布服务的主机可能不会出现。",14,muted)
txt(24,650,"设备可见，但无法列出共享",16,white,True)
txt(24,678,"勾选「指定共享名或子目录」，填 Movies 等共享名。",13.5,muted)
txt(24,706,"也可以手动添加 SMB 共享，示例地址为",13.5,muted)
txt(24,733,"192.168.1.20/Movies",15,mint,True)
pdf.showPage()

page(4,"选择片源，校准双眼","「切到 2D」和「切到 3D」只切换输出，保留片源格式。")
for i,(left,right) in enumerate([
    ("2D","普通电影，双屏时两眼画面相同。"),
    ("3D 左右","左右并排的平面立体电影。"),
    ("3D 左右 180°","前半球全景，转到边界会出现黑边。"),
    ("3D 左右 360°","完整球面，左右可连续环视。")]):
    y=163+42*i
    txt(24,y,left,15,mint,True)
    txt(152,y,right,13.8,white)
    line(y+16)
txt(24,333,"「眼镜输出」可选自动、单画面或左右双屏。",14,muted)
txt(24,355,"自动模式下，眼镜从 32∶9 回到 16∶9 会恢复单画面。",14,muted)
txt(24,377,"分辨率没变时，用手机遥控器上的快捷按钮切换。",14,muted)
txt(24,417,"模拟瞳距",20,white,True)
image("calibration.png",24,439,384,108)
txt(24,581,"打开「画面设置」→「打开双眼校准」。",15,white,True)
txt(24,611,"从 64.0 mm 开始，双指滑动或点手机的加减键。",14,muted)
txt(24,635,"每次微调 0.5 mm，圆环自然重合后点对勾完成。",14,muted)
txt(24,659,"若景深方向颠倒，尝试「交换片源的左右眼」。",14,muted)
txt(24,706,"52 到 76 mm 是模拟刻度，只改变画面水平偏移。",13.5,gold)
txt(24,730,"它不会测量瞳距，也不会移动镜片。",13.5,gold)
pdf.showPage()

page(5,"全景环视与连接排查","默认使用触控板环视，观看全景无需开启 USB 头控。")
image("panorama.jpg",24,142,384,216)
txt(24,392,"滑动环视，点准星回正",17,mint,True)
txt(24,419,"菜单隐藏后，单指滑动转向，双指捏合缩放。",14,muted)
txt(24,442,"180° 和 360° 均支持左右排列的等距柱状投影。",14,muted)
txt(24,484,"手机仍显示「手机预览」",17,white,True)
txt(24,510,"若 DeX 占用外屏，请切回屏幕镜像，在手机上打开",14,muted)
txt(24,533,"应用，点右上角连接状态 →「自动检测外屏」。",14,muted)
txt(24,556,"系统须向应用提供可独立使用的外接显示器。",14,muted)
link(24,585,"查看三星 DeX 设置说明","https://www.samsung.com/us/support/troubleshoot/TSG10007466/")
line(608)
txt(24,641,"验证范围",16,gold,True)
txt(24,669,"已在 S25 Ultra 上通过 SMB 实测两段 8K 视频。",13.5,muted)
txt(24,692,"画面来自双屏模拟器，尚未实测 GT 的光学效果。",13.5,muted)
txt(24,715,"实验头控默认关闭，若未识别眼镜可继续用触控板。",13.5,muted)
pdf.showPage()
pdf.save()
