package cn.neobuddy.input;

import android.graphics.*;
import android.graphics.drawable.Drawable;

// 24 unit strokes keep the controls on the same baseline and scale with screen density.
final class Art extends Drawable {
    String id;
    int color,size;
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    Art(String glyph,int tint,int pixels){id=glyph;color=tint;size=pixels;setBounds(0,0,size,size);}
    public int getIntrinsicWidth(){return size;}
    public int getIntrinsicHeight(){return size;}
    public void setAlpha(int alpha){color=Color.argb(alpha,Color.red(color),Color.green(color),Color.blue(color));invalidateSelf();}
    public void setColorFilter(ColorFilter filter){p.setColorFilter(filter);}
    public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    void line(Canvas c,float a,float b,float x,float y){c.drawLine(a,b,x,y,p);}
    void track(Canvas c,float... xy){
        Path s=new Path();s.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length;i+=2)s.lineTo(xy[i],xy[i+1]);c.drawPath(s,p);
    }
    void dot(Canvas c,float x,float y,float r){p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,r,p);p.setStyle(Paint.Style.STROKE);}
    public void draw(Canvas c){
        Rect b=getBounds();float w=b.width(),h=b.height();
        c.save();c.translate(b.left,b.top);
        if(id.equals("wave")){wave(c,w,h);c.restore();return;}
        c.scale(w/24f,h/24f);p.setColor(color);p.setStrokeWidth(1.85f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setStyle(Paint.Style.STROKE);
        switch(id){
            case "logo":
                p.setStyle(Paint.Style.FILL);p.setShader(new LinearGradient(4,1,18,23,0xff20c778,0xff078967,Shader.TileMode.CLAMP));c.drawRoundRect(0,0,24,24,7,7,p);p.setShader(null);
                p.setStyle(Paint.Style.STROKE);p.setColor(Color.WHITE);p.setStrokeWidth(2.25f);
                line(c,5,10,5,14);line(c,9,7,9,17);line(c,13,4.5f,13,19.5f);track(c,17,9,20,12,17,15);break;
            case "backspace":track(c,2,12,8,5,21,5,21,19,8,19,2,12);line(c,11,9,17,15);line(c,17,9,11,15);break;
            case "tap":c.drawCircle(12,12,9,p);dot(c,12,12,4);break;
            case "stop":c.drawRoundRect(5,5,19,19,3,3,p);break;
            case "radio":c.drawRoundRect(5,6,19,22,3,3,p);line(c,8,2,8,6);line(c,14,4,16,4);line(c,9,11,15,11);line(c,9,14,15,14);dot(c,12,18,1);break;
            case "pause":line(c,8,5,8,19);line(c,16,5,16,19);break;
            case "play":track(c,7,4,19,12,7,20,7,4);break;
            case "mic":c.drawRoundRect(8,2,16,15,4,4,p);c.drawArc(4,4,20,19,0,180,false,p);line(c,4,10,4,12);line(c,20,10,20,12);line(c,12,19,12,22);line(c,9,22,15,22);break;
            case "history": c.drawArc(3,3,21,21,212,318,false,p);track(c,2,4,2,9,7,9);track(c,12,7,12,12,15.5f,14);break;
            case "settings":
                for(int j=0;j<3;j++){float y=5+j*7,x=j==1?15:9;line(c,3,y,x-2.5f,y);line(c,x+2.5f,y,21,y);c.drawCircle(x,y,2.4f,p);}break;
            case "desktop":c.drawRoundRect(2,3.5f,22,17,2.3f,2.3f,p);line(c,12,17,12,21);line(c,8,21,16,21);break;
            case "arrow":track(c,9,5,16,12,9,19);break;
            case "chev":track(c,6,10,12,16,18,10);break;
            case "close":line(c,6,6,18,18);line(c,6,18,18,6);break;
            case "plus":line(c,5,12,19,12);line(c,12,5,12,19);break;
            case "check":track(c,4,12,9,17,20,6);break;
            case "back":track(c,14,5,7,12,14,19);break;
            case "undo":case "redo":
                if(id.equals("redo"))c.scale(-1,1,12,12);
                track(c,8,4,3,9,8,14);Path q=new Path();q.moveTo(3,9);q.lineTo(15,9);q.cubicTo(22,9,22,20,15,20);q.lineTo(11,20);c.drawPath(q,p);break;
            case "bin":line(c,3,6,21,6);track(c,9,5,10,3,14,3,15,5);track(c,5,7,6,20,7,21,17,21,18,20,19,7);line(c,10,10,10,17);line(c,14,10,14,17);break;
            case "expandPreview":
                track(c,4,10,4,4,10,4);track(c,14,20,20,20,20,14);
                line(c,4,4,10,10);line(c,20,20,14,14);break;
            case "compactPreview":
                track(c,4,10,10,10,10,4);track(c,14,20,14,14,20,14);
                line(c,4,4,10,10);line(c,20,20,14,14);break;
            case "focus":for(int j=0;j<4;j++){track(c,3,8,3,4,4,3,8,3);c.rotate(90,12,12);}c.drawCircle(12,12,3.7f,p);break;
            case "grid":for(int j=0;j<4;j++){c.drawRoundRect(3,3,10,10,2,2,p);c.rotate(90,12,12);}break;
            case "chat":c.drawRoundRect(3,3,21,18,4,4,p);track(c,7,18,6,22,12,18);line(c,7,9,17,9);line(c,7,13,13,13);break;
            case "pen":track(c,4,16,16,4,18,3,21,6,20,8,8,20,3,21,4,16);line(c,14,6,18,10);line(c,13,20,21,20);break;
            case "more":for(int j=0;j<3;j++)dot(c,5+j*7,12,1.75f);break;
            case "send":track(c,3,10,21,3,15,21,11,13,3,10);line(c,11,13,21,3);break;
            case "enter":track(c,20,5,20,14,4,14);track(c,9,9,4,14,9,19);break;
            case "clip":c.drawRoundRect(5,5,19,22,2,2,p);c.drawRoundRect(9,2,15,7,1,1,p);line(c,9,12,15,12);line(c,9,16,13,16);break;
            case "copy":c.drawRoundRect(8,8,21,21,2,2,p);track(c,5,16,3,16,3,4,4,3,16,3,16,5);break;
            case "star":track(c,12,2.5f,15,8.5f,22,9.5f,17,14.4f,18,21,12,18,6,21,7,14.4f,2,9.5f,9,8.5f,12,2.5f);break;
            case "search":c.drawCircle(10.5f,10.5f,7.5f,p);line(c,16,16,21,21);break;
            case "book":c.drawRoundRect(4,3,20,21,2,2,p);line(c,8,3,8,21);line(c,11,8,16,8);line(c,11,12,14,12);break;
            case "stats":track(c,5,19,5,13);track(c,12,19,12,5);track(c,19,19,19,9);break;
            case "pulse":track(c,2,12,6,12,9,4,14,20,17,12,22,12);break;
            case "eye":Path eye=new Path();eye.moveTo(2,12);eye.cubicTo(7,2,17,2,22,12);eye.cubicTo(17,22,7,22,2,12);c.drawPath(eye,p);c.drawCircle(12,12,3,p);break;
            case "restore":track(c,18,6,6,18);track(c,6,8,6,18,16,18);break;
            case "phone":c.drawRoundRect(6,2,18,22,3,3,p);line(c,10,18,14,18);break;
            case "bolt":track(c,14,2,4,14,11,14,10,22,20,10,13,10,14,2);break;
            case "moon":Path moon=new Path();moon.moveTo(11,3);moon.cubicTo(9,9,14,15,21,14);moon.cubicTo(16,28,0,20,4,9);moon.quadTo(6,4,11,3);c.drawPath(moon,p);break;
            case "lock":c.drawRoundRect(4,10,20,22,3,3,p);c.drawArc(7,2,17,14,180,180,false,p);line(c,7,8,7,10);line(c,17,8,17,10);line(c,12,15,12,17);break;
            default:dot(c,12,12,4);
        }
        c.restore();
    }
    void wave(Canvas c,float w,float h){
        float r=Math.min(h*.26f,w*.066f);
        Path clip=new Path();clip.addRoundRect(0,0,w,h,r,r,Path.Direction.CW);c.clipPath(clip);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(w*.07f,0,w,h*.65f,new int[]{0xff17191c,0xff282626,0xff3b3230},null,Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,p);
        p.setShader(new RadialGradient(w*.8f,h*1.05f,h*1.05f,0x55ff8743,0x00ff8743,Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,p);
        p.setShader(null);p.setColor(0x33d6e5ff);
        for(int i=0;i<15;i++)for(int j=0;j<8;j++)c.drawCircle((.56f+.031f*i)*w,(.08f+.123f*j)*h,w*.00165f,p);
        p.setStyle(Paint.Style.STROKE);
        for(int j=0;j<2;j++){
            p.setShader(new LinearGradient(w*.45f,0,w,h*.18f,j==0?new int[]{0x00ff8732,0x99ffb16a,0xeeffce88,0x55ffb56d}:new int[]{0x00ff5e27,0xb0ff7733,0xcaff6130,0x33ffc188},null,Shader.TileMode.CLAMP));
            for(int i=0;i<21;i++){
                Path path=new Path();float k=i/20f;
                for(int x=0;x<=160;x++){
                    double t=x/160.0;
                    double val=j==0 ? .48+.18*k+(.28-.05*k)*Math.sin(t*8.4+.15+k*2.45)*Math.sin(t*2.58):.59-.14*k+(.105+.14*k)*Math.sin(10*t+1.1-1.95*k)*Math.sin(t*2.15);
                    float a=w*(.43f+.59f*(float)t),b=h*(float)val;
                    if(x==0)path.moveTo(a,b);else path.lineTo(a,b);
                }
                p.setStrokeWidth(Math.max(w*(i==20?.004f:.00165f),.75f));p.setAlpha(i==20?255:135);c.drawPath(path,p);
            }
        }
        p.setAlpha(255);p.setShader(null);
    }
}