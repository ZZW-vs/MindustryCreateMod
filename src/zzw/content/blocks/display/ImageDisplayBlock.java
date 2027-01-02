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
import arc.util.Scaling;
import arc.util.Time;
import mindustry.Vars;
import mindustry.gen.Tex;
import mindustry.graphics.Layer;
import mindustry.ui.Styles;

/**
 * 图片展示台。内置图片之外, 游戏数据目录 create-photos/ 下的 png/jpg 也会列出。
 * 图片按需加载一次并缓存。
 */
public class ImageDisplayBlock extends DisplayBlock{
    private static final String[] builtin = {"Teto_Q.jpg", "Teto_R_Q.jpg", "Teto_Ts_Q.jpg",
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
                Fi file = key.startsWith("*") ? custom().child(key.substring(1)) : Vars.tree.get("photo/" + key);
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

    public class ImageDisplayBuild extends DisplayBuild{
        private float spin;

        @Override
        float[] defaults(){
            return new float[]{1f, 0f, 0f, 0f, 1f};
        }

        @Override
        String defaultKey(){
            return builtin[0];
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
