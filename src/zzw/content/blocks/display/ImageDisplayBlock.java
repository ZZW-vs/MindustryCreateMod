package zzw.content.blocks.display;

import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.Texture;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.scene.style.TextureRegionDrawable;
import arc.scene.ui.layout.Table;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.OS;
import arc.util.Scaling;
import arc.util.Time;
import mindustry.Vars;
import mindustry.gen.Tex;
import mindustry.graphics.Layer;
import mindustry.mod.Mods;
import mindustry.ui.Styles;

/**
 * 图片展示台。内置图片之外, 游戏数据目录 create-photos/ 下的 png/jpg 也会列出。
 * 图片按需加载一次并缓存。
 */
public class ImageDisplayBlock extends DisplayBlock{
    /** 放下时默认展示的图, 名字必须和 assets/photo 下的文件名完全一致 */
    private static final String defaultImage = "解密后的简介内容.png";
    private static final String[] builtin = {defaultImage, "Teto_Q.jpg", "Teto_R_Q.jpg", "Teto_Ts_Q.jpg",
        "头顶尖尖的初音未来_Q.jpg", "Vultures.png", "Void.png", "Vulture_original.png"};
    private static final ObjectMap<String, TextureRegion> cache = new ObjectMap<>();

    public ImageDisplayBlock(String name){
        super(name);
    }

    private static Fi custom(){
        return Vars.dataDirectory.child("create-photos");
    }

    private static Seq<String> list(){
        Seq<String> out = new Seq<>(builtin);
        custom().mkdirs();
        for(Fi f : custom().list()){
            String e = f.extension().toLowerCase();
            if(e.equals("png") || e.equals("jpg") || e.equals("jpeg")) out.add("*" + f.name());
        }
        return out;
    }

    private static TextureRegion region(String key){
        if(!cache.containsKey(key)){
            TextureRegion result = null;
            try{
                Fi file = key.startsWith("*") ? custom().child(key.substring(1)) : builtinFile(key);
                if(file.exists()){
                    Texture tex = new Texture(file, true);
                    tex.setFilter(Texture.TextureFilter.mipMapLinearLinear, Texture.TextureFilter.linear);
                    result = new TextureRegion(tex);
                }
            }catch(Exception e){
                Log.err("[Create] 图片读取失败 " + key, e);
            }
            cache.put(key, result);
        }
        return cache.get(key);
    }

    /**
     * 内置图文件。assets/photo 不在贴图图集里, 只能按文件读;
     * 优先查全局资源树, 目录版模组的键会带 assets/ 前缀, 故再回退到模组根目录。
     */
    private static Fi builtinFile(String key){
        Fi file = Vars.tree.get("photo/" + key);
        if(file.exists()) return file;
        Mods.LoadedMod mod = Vars.mods.getMod("create");
        if(mod != null){
            Fi alt = mod.root.child("assets/photo").child(key);
            if(alt.exists()) return alt;
            alt = mod.root.child("photo").child(key);
            if(alt.exists()) return alt;
        }
        return file;
    }

    /** 用系统文件管理器打开 create-photos/, 失败只弹提示, 不影响 UI */
    private static void openFolder(){
        Fi dir = custom();
        dir.mkdirs();
        String path = dir.absolutePath();
        if(openWithDesktop(dir) || openWithCommand(path)) return;
        Vars.ui.showInfo("[scarlet]无法自动打开文件夹[]\n\n请手动打开:\n[accent]" + path);
    }

    private static boolean openWithDesktop(Fi dir){
        if(Vars.android) return false;
        try{
            java.awt.Desktop desktop = java.awt.Desktop.getDesktop();
            if(!desktop.isSupported(java.awt.Desktop.Action.OPEN)) return false;
            desktop.open(dir.file());
            return true;
        }catch(Throwable e){
            Log.warn("[Create] Desktop.open 打开图片目录失败: @", e.toString());
            return false;
        }
    }

    private static boolean openWithCommand(String path){
        if(Vars.android) return false;
        try{
            String[] cmd = OS.isWindows ? new String[]{"explorer.exe", path}
                : OS.isMac ? new String[]{"open", path}
                : new String[]{"xdg-open", path};
            new ProcessBuilder(cmd).start();
            return true;
        }catch(Throwable e){
            Log.warn("[Create] 命令行打开图片目录失败: @", e.toString());
            return false;
        }
    }

    public class ImageDisplayBuild extends DisplayBuild{
        private float spin;

        @Override
        float[] defaults(){
            return new float[]{1f, 0f, 0f, 0f, 1f};
        }

        @Override
        String defaultKey(){
            return defaultImage;
        }

        @Override
        public void updateTile(){
            spin = (spin + params[2] * Time.delta) % 360f;
        }

        @Override
        void drawContent(){
            TextureRegion img = region(key);
            if(img == null) return;
            // 长边 = 6 格 * 缩放
            float k = 48f * params[0] / Math.max(img.width, img.height);
            Draw.z(Layer.blockOver);
            Draw.color(Color.white, params[4]);
            Draw.rect(img, x, y + params[3], img.width * k, img.height * k, params[1] + spin);
            Draw.color();
        }

        @Override
        public void buildConfiguration(Table table){
            table.table(Tex.pane, t -> {
                t.margin(10f);
                t.add("[accent]图片展示台").row();
                t.pane(g -> {
                    int n = 0;
                    for(String name : list()){
                        TextureRegion img = region(name);
                        if(img == null) continue;
                        g.button(b -> b.image(new TextureRegionDrawable(img)).size(60f).scaling(Scaling.fit),
                            Styles.flatTogglet, () -> select(name)).size(70f).pad(2f).checked(b -> key.equals(name));
                        if(++n % 4 == 0) g.row();
                    }
                }).maxHeight(230f).padTop(6f).row();
                t.add("[gray]自定义图片放入数据目录 create-photos/").padTop(4f).row();
                t.button("[accent]打开图片存放文件夹", Styles.flatt, ImageDisplayBlock::openFolder)
                    .growX().height(46f).padTop(4f).row();
                t.table(s -> {
                    slider(s, "大小", 0.2f, 4f, 0.1f, () -> params[0], v -> set(0, v));
                    slider(s, "角度", -180f, 180f, 5f, () -> params[1], v -> set(1, v));
                    slider(s, "转速", -3f, 3f, 0.1f, () -> params[2], v -> set(2, v));
                    slider(s, "高度", -40f, 80f, 2f, () -> params[3], v -> set(3, v));
                    slider(s, "透明", 0.1f, 1f, 0.05f, () -> params[4], v -> set(4, v));
                }).padTop(6f);
            });
        }
    }
}
