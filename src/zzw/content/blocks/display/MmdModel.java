package zzw.content.blocks.display;

import arc.files.Fi;
import arc.graphics.Gl;
import arc.graphics.Mesh;
import arc.graphics.Texture;
import arc.graphics.VertexAttribute;
import arc.graphics.gl.Shader;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Log;
import mindustry.Vars;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.zip.InflaterInputStream;

/** 静态 GPU 网格模型: 顶点只上传一次, 旋转在着色器里完成, 遮挡由深度缓冲解决。 */
public class MmdModel{
    private static final ObjectMap<String, MmdModel> cache = new ObjectMap<>();
    private static final ObjectMap<String, Texture> textures = new ObjectMap<>();
    private static Shader shader;

    private static final String vert = """
        attribute vec4 a_position;
        attribute vec3 a_normal;
        attribute vec2 a_texCoord0;
        uniform vec2 u_yaw;
        uniform vec2 u_pitch;
        uniform vec2 u_scale;
        varying vec2 v_uv;
        varying float v_light;
        vec3 turn(vec3 p){
            vec3 q = vec3(p.x * u_yaw.x + p.z * u_yaw.y, p.y, p.z * u_yaw.x - p.x * u_yaw.y);
            return vec3(q.x, q.y * u_pitch.x - q.z * u_pitch.y, q.z * u_pitch.x + q.y * u_pitch.y);
        }
        void main(){
            vec3 p = turn(a_position.xyz);
            v_uv = a_texCoord0;
            v_light = 0.82 + 0.18 * smoothstep(-0.1, 0.5, dot(turn(a_normal), vec3(-0.3, 0.45, 0.84)));
            gl_Position = vec4(p.x * u_scale.x, p.y * u_scale.y, -p.z * 0.6, 1.0);
        }
        """;
    private static final String frag = """
        uniform sampler2D u_texture;
        uniform vec4 u_color;
        varying vec2 v_uv;
        varying float v_light;
        void main(){
            vec4 c = texture2D(u_texture, v_uv) * u_color;
            if(c.a < 0.4) discard;
            gl_FragColor = vec4(c.rgb * v_light, 1.0);
        }
        """;

    private static class Part{
        Mesh mesh;
        Texture texture;
        float r, g, b;
    }

    private final Seq<Part> parts = new Seq<>();
    private static Texture white;

    /** 读取失败返回 null (只尝试一次)。 */
    public static MmdModel get(String name){
        if(!cache.containsKey(name)){
            MmdModel model = null;
            try{
                model = load(name);
            }catch(Exception e){
                Log.err("[Create] 无法读取模型 " + name, e);
            }
            cache.put(name, model);
        }
        return cache.get(name);
    }

    private static Texture texture(String name){
        if(name.isEmpty()){
            if(white == null){
                arc.graphics.Pixmap p = new arc.graphics.Pixmap(1, 1);
                p.fill(arc.graphics.Color.white);
                white = new Texture(p);
                p.dispose();
            }
            return white;
        }
        Texture tex = textures.get(name);
        if(tex == null){
            tex = new Texture(Vars.tree.get("mmd/" + name), true);
            tex.setFilter(Texture.TextureFilter.mipMapLinearLinear, Texture.TextureFilter.linear);
            tex.setWrap(Texture.TextureWrap.repeat);
            textures.put(name, tex);
        }
        return tex;
    }

    private static MmdModel load(String name) throws IOException{
        Fi file = Vars.tree.get("mmd/" + name + ".zmdl");
        MmdModel model = new MmdModel();
        try(DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(file.read()), 1 << 16))){
            int groups = in.readInt();
            for(int g = 0; g < groups; g++){
                Part part = new Part();
                part.texture = texture(in.readUTF());
                part.r = in.readUnsignedByte() / 255f;
                part.g = in.readUnsignedByte() / 255f;
                part.b = in.readUnsignedByte() / 255f;
                in.readUnsignedByte();
                int count = in.readInt();
                float[] data = new float[count * 8];
                for(int i = 0, o = 0; i < count; i++){
                    data[o++] = in.readFloat();
                    data[o++] = in.readFloat();
                    data[o++] = in.readFloat();
                    data[o++] = in.readByte() / 127f;
                    data[o++] = in.readByte() / 127f;
                    data[o++] = in.readByte() / 127f;
                    data[o++] = in.readFloat();
                    data[o++] = in.readFloat();
                }
                part.mesh = new Mesh(true, count, 0, VertexAttribute.position3, VertexAttribute.normal, VertexAttribute.texCoords);
                part.mesh.setVertices(data);
                model.parts.add(part);
            }
        }
        return model;
    }

    /** 渲染到当前帧缓冲 (调用方负责绑定与清屏)。 */
    public void render(float yaw, float pitch, float scaleX, float scaleY){
        if(shader == null) shader = new Shader(vert, frag);
        Gl.enable(Gl.depthTest);
        Gl.depthMask(true);
        Gl.depthFunc(Gl.lequal);
        Gl.clear(Gl.depthBufferBit);
        Gl.disable(Gl.blend);
        Gl.disable(Gl.cullFace);

        shader.bind();
        shader.setUniformi("u_texture", 0);
        shader.setUniformf("u_yaw", arc.math.Mathf.cosDeg(yaw), arc.math.Mathf.sinDeg(yaw));
        shader.setUniformf("u_pitch", arc.math.Mathf.cosDeg(pitch), arc.math.Mathf.sinDeg(pitch));
        shader.setUniformf("u_scale", scaleX, scaleY);
        for(Part part : parts){
            part.texture.bind(0);
            shader.setUniformf("u_color", part.r, part.g, part.b, 1f);
            part.mesh.render(shader, Gl.triangles);
        }

        Gl.disable(Gl.depthTest);
        Gl.depthMask(false);
        Gl.enable(Gl.blend);
    }
}
