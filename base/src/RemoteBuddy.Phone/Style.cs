// SPDX-License-Identifier: GPL-3.0-only
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Drawing.Text;
using System.Diagnostics;
using System.IO;
namespace RemoteBuddy.Phone;
sealed partial class BuddyWindow {
    readonly bool night=Microsoft.Win32.Registry.GetValue(@"HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize","AppsUseLightTheme",1) is 0;
    Color Palette(int day,int dark)=>Rgb(night?dark:day);
    static Color Rgb(int value)=>Color.FromArgb(unchecked((int)0xff000000)|value);
    Color Paper=>Palette(0xf5f5f6,0x111315);
    Color Card=>Palette(0xffffff,0x202327);
    Color Primary=>Palette(0xc0390d,0xff9065);
    Color ink=>Palette(0x191d32,0xeff0ff);
    Color subtle=>Palette(0x626b84,0xb9c1dc);
    Color line=>Palette(0xe5e6ef,0x30324a);
    int count;
    Button? pauseToggle;
    Action? PauseClick {get;set;}
    static GraphicsPath Shape(float x,float y,float w,float h,float r){
        float d=2*r;var p=new GraphicsPath();
        p.AddArc(x,y,d,d,180,90);p.AddArc(x+w-d,y,d,d,270,90);
        p.AddArc(x+w-d,y+h-d,d,d,0,90);p.AddArc(x,y+h-d,d,d,90,90);p.CloseFigure();return p;
    }
    static void TextAt(Graphics g,string s,Color color,float x,float y,float w,float h,float size,bool bold=false,bool right=false){
        using var b=new SolidBrush(color);
        using var f=new Font("Microsoft YaHei UI",size,bold?FontStyle.Bold:FontStyle.Regular,GraphicsUnit.Pixel);
        using var fmt=new StringFormat{Alignment=right?StringAlignment.Far:StringAlignment.Near,LineAlignment=StringAlignment.Center,Trimming=StringTrimming.EllipsisCharacter,FormatFlags=StringFormatFlags.NoWrap};
        g.DrawString(s,f,b,new RectangleF(x,y,w,h),fmt);
    }
    class Pill:Button{
        public Color Fill,Over;
        bool hover;
        public Pill(){Cursor=Cursors.Hand;FlatStyle=FlatStyle.Flat;FlatAppearance.BorderSize=0;DoubleBuffered=true;}
        protected override void OnMouseEnter(EventArgs e){base.OnMouseEnter(e);hover=true;Invalidate();}
        protected override void OnMouseLeave(EventArgs e){base.OnMouseLeave(e);hover=false;Invalidate();}
        protected override void OnPaint(PaintEventArgs e){
            var g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;g.Clear(BackColor);
            using var p=Shape(1,1,Width-2,Height-2,Math.Min(Height*.32f,14*DeviceDpi/96f));
            using var b=new SolidBrush(hover||Focused?Over:Fill);g.FillPath(b,p);
            TextRenderer.DrawText(g,Text,Font,ClientRectangle,ForeColor,TextFormatFlags.HorizontalCenter|TextFormatFlags.VerticalCenter|TextFormatFlags.SingleLine|TextFormatFlags.NoPrefix);
            if(Focused&&ShowFocusCues)ControlPaint.DrawFocusRectangle(g,Rectangle.Inflate(ClientRectangle,-6,-6));
        }
    }
    void BuildUI(){
        DoubleBuffered=true;BackColor=Paper;
        Font=new Font("Microsoft YaHei UI",10f);
        AutoScaleMode=AutoScaleMode.None;
        float ratio=DeviceDpi/96f;
        int U(int i)=>(int)Math.Round(i*ratio);
        ClientSize=new Size(U(544),U(510));
        void Place(Control c,int x,int y,int w,int h){c.SetBounds(U(x),U(y),U(w),U(h));Controls.Add(c);}
        Button Make(string label,int x,int y,int w,int h,int type,Action fn){
            var btn=new Pill{Text=label,BackColor=type==2?Card:Paper,ForeColor=type==1?(night?Paper:Color.White):type==2?Primary:ink,
                Fill=type==1?Primary:Card,
                Over=type==1?Palette(0xaa320b,0xffb596):Palette(0xffebe4,0x492c25)};
            Place(btn,x,y,w,h);btn.Click+=(_,_)=>fn();return btn;
        }
        var pause=Make("暂停接收",414,18,106,37,0,()=>PauseClick?.Invoke());
        pauseToggle=pause;
        box.Multiline=true;box.Name="BuddyTestField";box.AccessibleName="语音上屏试打区";box.ForeColor=ink;box.BackColor=Card;
        box.Font=new Font(Font.FontFamily,12);box.BorderStyle=BorderStyle.None;box.ScrollBars=ScrollBars.Vertical;
        box.HandleCreated+=(_,_)=>TestHandle=box.Handle;box.HandleDestroyed+=(_,_)=>TestHandle=0;
        box.GotFocus+=(_,_)=>Invalidate();box.LostFocus+=(_,_)=>Invalidate();
        Place(box,44,262,462,86);
        Make("清空",443,210,64,34,2,()=>{box.Clear();box.Focus();});
        result.Text="在这里试说一句。日常使用时，把光标放在需要输入的地方。";result.BackColor=Card;
        result.ForeColor=subtle;result.TextAlign=ContentAlignment.MiddleLeft;result.AutoEllipsis=true;
        Place(result,43,361,457,32);
        Make("蓝牙设置",24,447,111,43,0,()=>Open("ms-settings:bluetooth"));
        Make("连接指南",144,447,111,43,0,ConnectionGuide);
        unbind=Make("解除绑定",264,447,111,43,0,Forget);
        unbind.Enabled=HasTrusted;
        Make("后台接收",384,447,136,43,1,HidePanel);
        MouseDown+=(_,e)=>{var rect=new Rectangle(U(24),U(205),U(496),U(193));if(rect.Contains(e.Location))box.Focus();};
    }
    protected override void OnPaint(PaintEventArgs e){
        base.OnPaint(e);
        if(ClientSize.Width<1||box==null)return;
        var g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;g.TextRenderingHint=TextRenderingHint.AntiAliasGridFit;
        float scale=ClientSize.Width/544f;var state=g.Save();g.ScaleTransform(scale,scale);
        using var logo=Shape(24,17,38,38,12);
        using var logoInk=new LinearGradientBrush(new Rectangle(24,17,38,38),Rgb(0xff9252),Rgb(0xf3481e),50f);
        g.FillPath(logoInk,logo);
        using var stroke=new Pen(Color.White,3.5f){StartCap=LineCap.Round,EndCap=LineCap.Round};
        int[] bars=[3,8,12];
        for(int i=0;i<3;i++)g.DrawLine(stroke,32+i*6f,36-bars[i],32+i*6f,36+bars[i]);
        stroke.LineJoin=LineJoin.Round;
        g.DrawLines(stroke,new PointF[]{new(50,31),new(55,36),new(50,41)});
        TextAt(g,"语音上屏",ink,72,13,118,43,23,true);
        TextAt(g,"电脑接收端   3.6",subtle,195,17,176,39,13);
        using var panel=Shape(24,72,496,114,21);
        using var background=new LinearGradientBrush(new Rectangle(24,72,496,114),Rgb(0x101316),Rgb(0x393838),16f);
        g.FillPath(background,panel);var save=g.Save();g.SetClip(panel);
        for(int j=0;j<2;j++)for(int i=0;i<22;i++){
            float t=i/21f;
            using var lineBrush=new LinearGradientBrush(new Point(250,106),new Point(527,106),Color.FromArgb(0,171,214,252),Color.FromArgb(i==21?236:125,j==1?Rgb(0xffad58):Rgb(0xff6338)));
            using var wave=new Pen(lineBrush,i==21?1.8f:.85f);var pts=new PointF[151];
            for(int n=0;n<=150;n++){
                double x=n/150.0;
                var y=j==0?.48+.18*t+(.28-.05*t)*Math.Sin(8.4*x+.15+t*2.45)*Math.Sin(x*2.58):.59-.14*t+(.105+.14*t)*Math.Sin(10*x+1.1-1.95*t)*Math.Sin(x*2.15);
                pts[n]=new PointF(255+(float)x*268,72+(float)y*114);
            }
            g.DrawLines(wave,pts);
        }
        g.Restore(save);
        var tone=connected&&!paused?Rgb(0x98ffdf):Rgb(0xf8e3d8);
        using var dot=new SolidBrush(tone);g.FillEllipse(dot,46,94,7,7);
        TextAt(g,status.Text,tone,58,85,222,24,13);
        TextAt(g,Environment.MachineName,Color.White,44,108,295,35,22,true);
        TextAt(g,description.Text,Rgb(0xd3d7df),44,145,305,25,13);
        using var card=Shape(24,202,496,199,20);using var body=new SolidBrush(Card);g.FillPath(body,card);
        using var border=new Pen(box.Focused?Primary:line,box.Focused?1.6f:1f);g.DrawPath(border,card);
        TextAt(g,"语音输入测试",ink,42,209,180,37,16,true);
        using var div=new Pen(line);g.DrawLine(div,43,250,501,250);g.DrawLine(div,43,356,501,356);
        TextAt(g,"本次已输入 "+count+" 段",subtle,26,406,236,33,13);
        TextAt(g,"经典蓝牙   ·   仅传文字",subtle,264,406,254,33,13,false,true);
        g.Restore(state);
    }
    internal static void Preview(){
        using var a=new EventWaitHandle(false,EventResetMode.AutoReset);using var b=new EventWaitHandle(false,EventResetMode.AutoReset);
        using var f=new BuddyWindow(a,b);
        f.suffix="0000";f.hasPhone=true;f.RefreshStatus(true);
        _=f.Handle;
        foreach(Control c in f.Controls)_=c.Handle;
        using var canvas=new Bitmap(f.Width,f.Height);f.DrawToBitmap(canvas,new Rectangle(0,0,canvas.Width,canvas.Height));canvas.Save("Desktop-preview.png",ImageFormat.Png);
    }
}
