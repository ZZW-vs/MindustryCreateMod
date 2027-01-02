#define MAX_HOLES 8

#if defined(GL_ES) && defined(GL_FRAGMENT_PRECISION_HIGH)
precision highp float;
#endif

uniform sampler2D u_texture;
uniform vec2 u_texsize;
uniform vec4 u_holes[MAX_HOLES];
uniform int u_holes_count;
uniform vec2 u_invsize;
uniform float u_camscl;

varying vec2 v_texCoords;

void main(){
    vec2 pix = v_texCoords * u_texsize;
    vec2 tp = v_texCoords;
    float ring = 0.0;
    vec2 fringe = vec2(0.0);

    for(int i = 0; i < MAX_HOLES; i++){
        // u_holes_count 之外的槽位值未定义, 必须先判断
        if(i >= u_holes_count) break;

        vec4 h = u_holes[i];
        vec2 vp = pix - h.xy;
        float range = (9.1 + h.z * 20.8) * u_camscl;
        float d2 = dot(vp, vp);
        // 影响范围外的像素只做一次平方比较 (绝大多数像素走这里)
        if(d2 >= range * range) continue;

        float dist = sqrt(d2);
        float f = 1.0 - dist / range;          // 1 = 中心, 0 = 边缘
        float f2 = f * f;
        vec2 dir = vp / max(dist, 0.001);

        // 引力透镜: 向内吸 + 越靠中心扭得越狠
        vec2 warped = vp + dir * (h.z * 13.0 * f2);
        float ang = h.z * h.w * 0.0523599 * f2;
        float c = cos(ang), s = sin(ang);
        vec2 sw = vec2(warped.x * c - warped.y * s, warped.x * s + warped.y * c);
        tp += (sw - vp) * u_invsize;

        // 爱因斯坦环 (f≈0.45 处的窄带) 与色散量
        float band = max(0.0, 1.0 - abs(f - 0.45) * 7.0);
        float strength = clamp(h.z * 0.4, 0.0, 1.0);
        ring += band * band * strength;
        fringe += dir * (f2 * (1.0 - f) * strength * 7.0) * u_invsize;
    }

    vec4 color = texture2D(u_texture, tp);
    // 色散与环状提亮只在透镜范围内采样, 范围外零额外开销
    if(dot(fringe, fringe) > 0.0){
        color.r = texture2D(u_texture, tp + fringe).r;
        color.b = texture2D(u_texture, tp - fringe).b;
    }
    if(ring > 0.0){
        // 乘性提亮 + 少量冷色, 黑色背景上也能看见环, 不会让画面发黑
        color.rgb = color.rgb * (1.0 + ring * 0.6) + vec3(0.10, 0.16, 0.30) * min(ring, 1.0);
    }
    gl_FragColor = color;
}
