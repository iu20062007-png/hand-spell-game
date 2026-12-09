package com.iu20062007.handspell.core;

/** The 10 spells (v3 design): ids, names, colors, gesture hints (EN + AR). */
public class SpellBook {
    public static class Spell {
        public final String id, name, hintEn, hintAr;
        public final int color;
        Spell(String id, String name, int color, String hintEn, String hintAr) {
            this.id = id; this.name = name; this.color = color; this.hintEn = hintEn; this.hintAr = hintAr;
        }
    }

    public static final Spell[] SPELLS = {
        new Spell("cleave", "CLEAVE", 0xb48cff, "Pinch to grab, drag and release to throw, flick to cut", "اقرص للإمساك، اسحب واترك للقذف، وانفض للقطع"),
        new Spell("explosion", "EXPLOSION", 0xff8c3a, "Hold a fist to charge, then open your hand", "اقبض يدك للشحن… ثم افتحها"),
        new Spell("vermillion", "VERMILLION", 0xff3b4e, "Point, then thrust or flick to fire", "أشر بإصبعك وادفع للأمام أو انفض"),
        new Spell("zenith", "ZENITH", 0xffd23a, "Raise an open hand to form a sun, then throw it", "ارفع يداً مفتوحة لتصنع شمساً ثم اقذفها"),
        new Spell("zeus", "ZEUS", 0x57c8ff, "Tilt to aim, then throw (or tap a pinch) to strike", "أمِل يدك للتصويب ثم ارمِ لتضرب الصاعقة"),
        new Spell("ice", "ICE SHARDS", 0x9fe8ff, "Point and hold steady for a shard barrage", "أشر بإصبعك وثبّت يدك لعاصفة جليدية"),
        new Spell("meteor", "METEOR RAIN", 0xff6a3a, "Raise a fist and hold: meteors will fall", "ارفع قبضتك وثبّتها… لتهطل النيازك"),
        new Spell("slash", "SLASH", 0x4dffdb, "Swipe fast with a pointed finger: the line cuts", "حرّك إصبعك بسرعة وارسم خطاً — الخط يقطع"),
        new Spell("tornado", "TORNADO", 0x9fe870, "Circle your open hand, or raise and hold it", "ارسم دوائر بيد مفتوحة، أو ارفعها وثبّتها"),
        new Spell("gravity", "GRAVITY WELL", 0xc05aff, "Clench a fist, then open: a well swallows blocks", "اقبض يدك ثم افتحها — بئر جاذبية يبتلع الكتل"),
    };

    public static final String[] AR_NAMES = {
        "الإمساك والقطع", "الانفجار", "القرمزي", "الشمس", "صاعقة زيوس",
        "شظايا الجليد", "مطر النيازك", "القطع", "الإعصار", "بئر الجاذبية"
    };
}
