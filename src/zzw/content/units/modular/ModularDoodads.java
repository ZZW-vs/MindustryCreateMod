package zzw.content.units.modular;

import arc.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.math.geom.*;
import arc.struct.*;

/** 面板涂装 (doodad) 生成与调色板. */
class PanelDoodadType{
    Point2[] needsPoints;
    TextureRegion front, outline;
    public int w;
    public int h;

    public PanelDoodadType(Point2[] needsPoints, TextureRegion front, TextureRegion outline, int w, int h){
        this.needsPoints = needsPoints;
        this.front = front;
        this.outline = outline;
        this.w = w;
        this.h = h;
    }

    public PanelDoodad create(float x, float y, boolean flipped){
        return new PanelDoodad(this, x, y, flipped);
    }

    //from the corner
    public boolean canFit(ModularPart[][] grid, int x, int y){
        if(x + w >= grid.length || y + h >= grid[0].length){
            return false;
        }
        for(Point2 p : needsPoints){
            if(grid[p.x + x][p.x + y] == null || grid[p.x + x][p.x + y].type.open){
                return false;
            }
        }
        return true;
    }

    public static class PanelDoodad{
        public PanelDoodadType type;
        float x, y;
        boolean flipped;

        public PanelDoodad(PanelDoodadType type, float x, float y, boolean flipped){
            this.type = type;
            this.x = x;
            this.y = y;
            this.flipped = flipped;
        }

        public void drawTop(DrawTransform dt){
            dt.drawRectScl(type.front, x, y, flipped ? -1 : 1, 1);
        }

        public void drawOutline(DrawTransform dt){
            dt.drawRectScl(type.outline, x, y, flipped ? -1 : 1, 1);
        }
    }
}

class PanelDoodadPalette{
    public boolean center;
    public boolean sides;
    public int w, h;
    public Seq<PanelDoodadType> doodads = new Seq<>();
    int amount = 0;
    String name;

    public PanelDoodadPalette(boolean center, boolean sides, int w, int h, String name, int amount){
        this.center = center;
        this.sides = sides;
        this.w = w;
        this.h = h;
        this.amount = amount;
        this.name = name;
    }

    public void load(){
        Point2[] parray = new Point2[w * h];
        for(int i = 0; i < w * h; i++){
            parray[i] = new Point2(i % w, i / w);
        }
        for(int i = 0; i < amount; i++){
            PanelDoodadType d = new PanelDoodadType(parray, Core.atlas.find("create-doodad-" + name + "-" + (i + 1)), Core.atlas.find("create-doodad-" + name + "-outline-" + (i + 1)), w, h);
            doodads.add(d);
        }
    }

    public PanelDoodadType get(float b){
        return doodads.get((int)Mathf.clamp(doodads.size * b, 0, doodads.size - 1));
    }
}

class UnitDoodadGenerator{
    public static void initDoodads(int rngseed, Seq<PanelDoodadType.PanelDoodad> doodads, ModularConstruct construct){
        Rand rand = new Rand();
        rand.setSeed(rngseed);
        if(construct != null){
            if(construct.parts.length == 0){
                return;
            }
            boolean[][] filled = new boolean[construct.parts.length][construct.parts[0].length];

            int w = construct.parts.length;
            int h = construct.parts[0].length;
            int miny = 999, maxy = 0;
            for(int i = 0; i < w; i++){
                for(int j = 0; j < h; j++){
                    filled[i][j] = construct.parts[i][j] != null && !construct.parts[i][j].type.open;
                    if(filled[i][j]){
                        miny = Math.min(j, miny);
                        maxy = Math.max(j, maxy);
                    }
                }
            }

            float[][] lightness = new float[w][h];
            int tiles = 0;
            for(int i = 0; i < w; i++){
                for(int j = 0; j < h; j++){
                    lightness[i][j] = Mathf.clamp((0.5f - (1f - Mathf.map(j, miny, maxy, 0, 1))) * 2 + 1, 0, 1);
                    tiles += filled[i][j] ? 1 : 0;
                }
            }
            if(tiles == 0){
                return;
            }
            Seq<Point2> seeds = new Seq<>();
            int[][] seedspace = new int[w][h];
            int[][] seedspacebuf = new int[w][h];
            for(int i = 0; i < Math.max(Mathf.floor(Mathf.sqrt(tiles) / 2), 1); i++){
                int cnx = rand.random(0, Mathf.floor(w) - 1);
                int cny = rand.random(0, h - 1);
                while(!filled[cnx][cny]){
                    cnx = rand.random(0, Mathf.floor(w) - 1);
                    cny = rand.random(0, h - 1);
                }
                seeds.add(new Point2(cnx, cny));
                seedspace[cnx][cny] = seeds.size;
                if(filled[w - cnx - 1][cny]){
                    seedspace[w - cnx - 1][cny] = seeds.size;
                }
            }
            boolean hasEmpty = true;
            while(hasEmpty){
                hasEmpty = false;
                for(int i = 0; i < w; i++){
                    for(int j = 0; j < h; j++){
                        if(seedspace[i][j] != 0){
                            int seed = seedspace[i][j];
                            seedspacebuf[i][j] = seed;
                            if(i > 0 && seedspace[i - 1][j] == 0 && seedspacebuf[i - 1][j] < seed){
                                seedspacebuf[i - 1][j] = seed;
                            }
                            if(i < w - 1 && seedspace[i + 1][j] == 0 && seedspacebuf[i + 1][j] < seed){
                                seedspacebuf[i + 1][j] = seed;
                            }
                            if(j > 0 && seedspace[i][j - 1] == 0 && seedspacebuf[i][j - 1] < seed){
                                seedspacebuf[i][j - 1] = seed;
                            }
                            if(j < h - 1 && seedspace[i][j + 1] == 0 && seedspacebuf[i][j + 1] < seed){
                                seedspacebuf[i][j + 1] = seed;
                            }
                        }else{
                            hasEmpty = true;
                        }
                    }
                }
                for(int i = 0; i < w; i++){
                    for(int j = 0; j < h; j++){
                        seedspace[i][j] = seedspacebuf[i][j];
                    }
                }
            }
            for(int i = 0; i < Math.round(w / 2f) - 1; i++){
                for(int j = 0; j < h; j++){
                    float val = Mathf.map((i * 34.343f + j * 844.638f) % 1f, -0.1f, 0.1f);
                    lightness[i][j] += val;
                    lightness[w - i - 1][j] += val;
                }
            }
            for(int i = 0; i < w; i++){
                for(int j = 0; j < h; j++){

                    if(j > 0 && seedspace[i][j] != seedspace[i][j - 1]){
                        lightness[i][j] -= 0.5;
                    }
                    if(i == Math.round(w / 2f) - 1){
                        continue;
                    }
                    lightness[i][j] = Mathf.clamp(lightness[i][j], 0, 1);
                }
            }

            ///finally apply doodads
            boolean[][] placed = new boolean[construct.parts.length][construct.parts[0].length];
            float ox = -w * 0.5f;
            float oy = -h * 0.5f;
            int middlex = Math.round(w / 2f) - 1;
            Seq<PanelDoodadType> draw = new Seq<>();
            PanelDoodadType mirrored = null;
            for(int i = 0; i < Math.round(w / 2f); i++){
                for(int j = 0; j < h; j++){
                    mirrored = null;

                    if(filled[i][j] && !placed[i][j]){
                        draw.clear();
                        for(PanelDoodadPalette pal : ModularParts.unitDoodads){
                            if(pal.w == 1 && pal.h == 1){
                                draw.add(pal.get(1 - lightness[i][j]));
                            }else{
                                PanelDoodadType type = pal.get(1 - lightness[i][j]);
                                boolean allowed = false;
                                if((pal.w % 2 == 0 || pal.sides) && i + pal.w - 1 < middlex){
                                    allowed = true;
                                }
                                if(pal.center && i == middlex - (pal.w / 2)){
                                    allowed = true;
                                }
                                if(allowed && type.canFit(construct.parts, i, j)){
                                    draw.add(type);
                                }
                            }
                        }
                        PanelDoodadType doodad = draw.random(rand);
                        mirrored = doodad;

                        addDoodad(doodads, placed, get(doodad, i + ox, j + oy), i, j);
                    }
                    if(filled[w - i - 1][j] && !placed[w - i - 1][j]){
                        if(mirrored != null){
                            addDoodad(doodads, placed, get(mirrored, w - i - mirrored.w + ox, j + oy), w - i - mirrored.w, j);
                            continue;
                        }
                        draw.clear();
                        for(PanelDoodadPalette pal : ModularParts.unitDoodads){
                            if(pal.w == 1 && pal.h == 1){
                                draw.add(pal.get(1 - lightness[w - i - 1][j]));
                            }else{
                                PanelDoodadType type = pal.get(1 - lightness[w - i - 1][j]);
                                boolean allowed = false;
                                if((pal.w % 2 == 0 || pal.sides) && w - i - 1 > middlex){
                                    allowed = true;
                                }
                                if(allowed && type.canFit(construct.parts, i, j)){
                                    draw.add(type);
                                }
                            }
                        }
                        PanelDoodadType doodad = draw.random(rand);
                        addDoodad(doodads, placed, get(doodad, w - i - doodad.w + ox, j + oy), w - i - doodad.w, j);
                    }
                }
            }
        }
    }

    public static void addDoodad(Seq<PanelDoodadType.PanelDoodad> doodadlist, boolean[][] placed, PanelDoodadType.PanelDoodad p, int x, int y){
        doodadlist.add(p);
        for(int i = 0; i < p.type.w; i++){
            for(int j = 0; j < p.type.h; j++){
                placed[x + i][y + j] = true;
            }
        }
    }

    public static PanelDoodadType.PanelDoodad get(PanelDoodadType type, float x, float y){
        return type.create((type.w * 0.5f + x) * ModularPartType.partSize, (type.h * 0.5f + y) * ModularPartType.partSize, x > 0);
    }
}

class PartCategories{
    public static final String miscUnit = "unit-misc";
    public static final String weaponsUnit = "unit-weapons";
    public static final String movementUnit = "unit-movement";
    public static final String specialUnit = "unit-special";
}
