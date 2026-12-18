# 箭头加速激光 · 独立 Java 外库

给第三方 JS 模组使用的**源码级** Java 外库：aphelion 那种箭头形状的加速激光。
只依赖原版 `arc` / `mindustry` API，不引用 Create 项目的任何 `zzw.*` 类，可以整包塞进别人的 `src`。

## 1. 交付内容

```
arrow-laser-lib/
├── src/arrowlaser/
│   ├── ArrowLaserBulletType.java   ← 弹体（激光本体，核心）
│   ├── ArrowLaserFx.java           ← 开火 / 命中两个矢量特效（原 CombatFx + ScarFx 内联版）
│   └── ArrowLaserWeapon.java       ← 最小 Weapon 配置示例（可整个类删掉）
├── example/content/units/arrow-laser-demo.json   ← content JSON 的 "type" 写法示例
├── build.gradle / settings.gradle  ← 仅供独立编译验证，不参与主模组构建
└── README.md
```

放到对方模组里只需要 `src/arrowlaser/` 三个 `.java`（`ArrowLaserWeapon.java` 只是示例）。

## 2. 独立编译验证

```powershell
# 在本仓库根目录:
.\gradlew.bat -p arrow-laser-lib compileJava
```

- 依赖是 `compileOnly`（`arc-core` + `core`，版本 `v160.1`），**不打进产物**，运行时由游戏本体提供。
- 目标 Java 17，UTF-8 源码编码。
- 产物包名 `arrowlaser`，与主模组的 `zzw.*` 完全隔离，不会和现有编译产物重名。

## 3. 放进 JS 模组

对方的加载方式是"解包后的 `.class` 放在模组根目录"，所以：

```
<对方模组>/
├── mod.hjson                  ← java: true / main: <主类全类名>
├── arrowlaser/
│   ├── ArrowLaserBulletType.class
│   ├── ArrowLaserFx.class
│   └── ArrowLaserWeapon.class        ← 用不到就别带
├── content/units/xxx.json
└── assets/...
```

要点：

- `.class` **必须按包名放进 `arrowlaser/` 子目录**，不能全平铺在模组根目录，否则 `Class.forName("arrowlaser.ArrowLaserBulletType")` 找不到。
- 匿名内部类会额外生成 `ArrowLaserWeapon$1.class` 之类的文件，必须和主类一起拷，漏了会在运行期 `NoClassDefFoundError`。
- 编译这批 `.class` 时游戏依赖同样只能 `compileOnly`；第三方运行时库才打进去。可以直接参考本目录的 `build.gradle`。
- `mod.hjson` 里已经有 `java: true` 和 `main`，不需要额外注册——本库不带 `Mod` 主类，只提供类。

## 4. 用法

### 4.1 Java：单位武器

```java
weapons.add(new Weapon(""){{
    x = 0f; y = 0f; shootY = 6f;
    mirror = false; rotate = false; recoil = 0f;
    continuous = true;          // ★ 连续光束必须为 true
    reload = 6f * 60f;          // 一发激光的间隔
    shootSound = Sounds.beamMeltdown;
    bullet = new ArrowLaserBulletType(320f){{
        lifetime = 6f * 60f;    // 光束存活时长（≈ 满长维持时间）
        maxLength = 430f;       // 唯一长度口径
        width = 37f;
        collisionWidth = 16f;
        accel = 200f;
        laserSpeed = 9f;
        fadeTime = 90f;
        retractFade = true;     // 结束前收束回炮口
    }};
}});
```

「最小可用」只需要三行：`continuous = true`、`reload`、`lifetime`，其余字段都有默认值。

### 4.2 Java：炮台弹药

```java
new ItemTurret("my-turret"){{
    range = 430f;               // 与弹体 maxLength 保持一致
    ammoTypes.put(Items.surgeAlloy, new ArrowLaserBulletType(240f){{
        maxLength = 430f;
        lifetime = 240f;
    }});
}};
```

炮台按自身 `reload` 连发，每次开火新建一发激光弹体；`Turret.continuous` 与本库无关，不要照搬 `Weapon.continuous`。

### 4.3 JSON：`content/**/*.json` 的 `type` 写法

引擎对 `type` 的处理是：先查内置类型表，**带点号的字符串会走 `Class.forName` + 模组类加载器**，所以填全类名即可：

```json
{
  "type": "flying",
  "health": 2400,
  "hitSize": 26,
  "flying": true,
  "weapons": [
    {
      "type": "arrowlaser.ArrowLaserWeapon",
      "shootY": 8,
      "reload": 360,
      "continuous": true,
      "bullet": {
        "type": "arrowlaser.ArrowLaserBulletType",
        "damage": 240,
        "lifetime": 360,
        "maxLength": 320,
        "laserSpeed": 9,
        "accel": 160,
        "width": 26,
        "collisionWidth": 12,
        "fadeTime": 80,
        "retractFade": true
      }
    }
  ]
}
```

完整文件见 [example/content/units/arrow-laser-demo.json](example/content/units/arrow-laser-demo.json)（JSON 里没写注释，说明都在本节）：

- `"type": "flying"` 是**单位实体类型**（`flying/mech/legs/naval/payload/missile/tether/crawl`），不是类名。
- 武器对象里的 `type` 才是全类名；`bullet` 里也可以再写一次全类名覆盖弹体。
- `ArrowLaserBulletType` 特意提供了**无参构造器**——JSON 反射实例化只认无参构造器，没有就会 `NoSuchMethodException`。
- 类名写错**不会报错**：`resolve()` 会静默退回默认类型（`Weapon` / `BasicBulletType`），只在日志里留一条 `No type '...' found, defaulting to ...`。表现就是"激光变成了普通子弹"，排查时先看日志。

## 5. 弹体字段

| 字段 | 默认 | 说明 |
|---|---|---|
| `maxLength` | `1000` | 唯一长度口径：光束实际长度、`range`、`drawSize` 全部由它推导 |
| `laserSpeed` | `15` | 伸展速度上限（像素/tick） |
| `accel` | `25` | 加速度系数，越大伸展越慢；`≤0.01` 时直接满长 |
| `width` | `12` | 绘制宽度，箭镞尺寸按它缩放 |
| `collisionWidth` | `8` | 伤害判定半径（线段到目标中心的距离阈值） |
| `fadeTime` | `60` | 生命末期淡出/收束时长（tick） |
| `fadeInTime` | `8` | 出生淡入时长 |
| `retractFade` | `false` | 结束前把可见长度收束回炮口（只影响视觉，不改伤害） |
| `oscOffset` / `oscScl` | `1.4` / `1.1` | 各层叠色的脉动相位/频率 |
| `colors` | 四层橙白 | 由外到内叠色，最后一层最亮 |
| `lifetime` | `300` | 库内给的安全默认值，实际请按光束节奏显式设置 |
| `shootEffect` / `hitEffect` | `ArrowLaserFx.shoot` / `.hit` | 置 `Fx.none` 可关闭 |
| `hitColor` | `Pal.meltdownHit` | 同时决定两个特效的取色 |

机制要点：

- 长度增长用闭式公式 `velocity = min(laserSpeed, n(n-1)/(2·accel))`，逐 tick 累加到 `maxLength` 封顶。
- 每 5 tick 对光束线段结算一次伤害（建筑按"点到线段距离"过滤，单位同理），所以 `damage` 是"每次结算"的量，`continuousDamage()` 已按 `damage/5*60` 换算。
- 命中特效只在**最远命中点**播放一次，穿透不会沿线刷满火花。
- 撞到 `block.absorbLasers` 的建筑会截断光束长度。

## 6. 使用方必看的坑

1. **连续光束的 `continuous`**：`Weapon.continuous` 必须 `true`。否则激光只打一发、弹体还在场上但武器不再维持，视觉上就是"闪一下就没了"。
2. **`maxLength` 是唯一口径**：不要再乘 1.5 之类的系数。炮台/单位的 `range` 直接写 `maxLength`，面板射程和真实攻击距离才一致。
3. **`lifetime` 要 ≥ 伸展到满长所需时间**，否则光束到死都长不满。估算方式：未封顶时第 `n` tick 的速度是 `n(n-1)/(2·accel)`，长度约 `t³/(6·accel)`；`n ≈ sqrt(2·accel·laserSpeed)` 时到达 `laserSpeed` 上限，之后按 `laserSpeed` 线性增长。（例：`accel=200, laserSpeed=9, maxLength=430` → 约 90 tick ≈ 1.5 秒满长。）
4. **类名不能混淆**：本库是 `arrowlaser.ArrowLaserBulletType`，和 Create 内部的 `zzw.content.units.bullets.AcceleratingLaserBulletType`、`Z_Bullets.AcceleratingLaserBulletType` 是三个不同的类。JSON / 反射里必须写全类名，写短名会静默退化成原版类型。
5. **`b.fdata` 不要碰**：光束当前长度存在 `Bullet.fdata`（引擎给自定义弹体留的浮点槽）里。这只是内部实现——使用方不要在 JS / JSON / 自己的逻辑里读写它，也不要让另一个同样占用 `fdata` 的自定义弹体复用同一发子弹。要读长度请在子类里重写 `update` 并自己取 `b.fdata`。
6. **武器贴图名要带模组前缀**：`Weapon.load()` 直接 `Core.atlas.find(name)`，不会自动加前缀。示例里 `name` 留空（不绘制炮管但照常开火），需要贴图时写 `"<你的模组名>-arrow-laser"` 并放同名 png。
7. **多弹体共用同一时间槽**：`update` 用了 `b.timer(0, 5f)`，子类若要额外定时器请用 `b.timer(1, ...)` 起。

## 7. 跨版本可能断的 API

库本身只在 160.1 上验证过。下面这些是**最容易在游戏更新时编译失败或语义变化**的点，升级时优先检查：

| 位置 | 用到的 API | 风险 |
|---|---|---|
| 弹体 | `BulletType` 的 `pierce / collides / impact / hittable / absorbable / keepVelocity / despawnHit / absorbable / buildingDamageMultiplier / knockback / status / statusDuration / drawSize / range` | 字段被改名或语义调整 |
| 弹体 | 重写 `estimateDPS()` / `continuousDamage()` | 方法签名变动，且数值依赖"5 tick 结算" |
| 弹体 | `Bullet.fdata`、`Bullet.timer(int, float)`、`Bullet.dst(x, y)`、`Bullet.rotation()` | 生成的实体接口，跨大版本常改 |
| 碰撞 | `Units.nearbyEnemies(Team, x, y, radius, Cons)`、`Vars.indexer.eachBlock(...)`、`Intersector.distanceSegmentPoint` | 参数顺序/重载变化 |
| 碰撞 | `Block.absorbLasers`、`Building.damage(float)`、`Unit.hittable()` | 原版机制调整 |
| 绘制 | `Drawf.light(x, y, x2, y2, radius, color, opacity)`、`Drawf.tri`、`Fill.tri/circle`、`Lines.line/stroke/lineAngle` | 绘制 API 改名 |
| 特效 | `Effect(float, Cons<EffectContainer>)`、`e.scaled/fin/fout/finpow/id`、`Angles.randLenVectors` | 特效容器 API 调整 |
| 武器 | `Weapon.continuous / alwaysContinuous / cooldownTime / reload / shootStatus / shootStatusDuration / bullet` | 连发与状态逻辑调整 |
| 颜色 | `Pal.meltdownHit` | 常量改名 |

另外：`Weapon(String name)` 这个构造器是**库自带的约定**（`ArrowLaserWeapon` 里 `super("")`），不是游戏 API；只想改配色时改 `hitColor`，别去动特效类内部。

## 8. 与 Create 内部版本的差异

机制完全一致（长度口径、闭式速度公式、`checkLaserCollision` 里播 `hitEffect`），只有三处为"对外库"做的调整：

1. 开火/命中特效内联到 `ArrowLaserFx`，去掉 `CombatFx` / `ScarFx` / `UnityPal` 依赖；
2. 默认挂上 `shootEffect` / `hitEffect` / `hitColor`（内部版默认是 `Fx.none`，由每个武器单独配置）；
3. 增加无参构造器与默认 `lifetime = 300`，让 JSON / 反射开箱可用。
