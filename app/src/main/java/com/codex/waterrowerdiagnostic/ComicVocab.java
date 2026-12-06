package com.codex.waterrowerdiagnostic;

import java.util.Arrays;
import java.util.List;

/**
 * The words an issue may use. The validator checks every panel against these, and the art draws
 * every one of them - so a name added here must be drawn in the matching Comic* class, and a name
 * drawn there must be listed here. See COMICS.md for what each one should look like.
 */
final class ComicVocab {

    private ComicVocab() {
    }

    /** Backgrounds ({@code ComicScenes}). The last four are special: plain, or drawn by ComicIcons. */
    static final List<String> SCENES = Arrays.asList(
            "sea", "harbour", "lighthouse", "beach", "river", "lake", "city", "rooftop", "forest",
            "mountain", "desert", "sky", "space", "station", "cave", "castle", "room", "lab",
            "workshop", "stage", "stadium", "underwater",
            "black", "white", "burst", "icon");

    static final List<String> TIMES = Arrays.asList("day", "dusk", "night");

    static final List<String> WEATHER = Arrays.asList("clear", "rain", "storm", "fog", "snow");

    /** wide: whole bodies, small; medium: thigh up; close: head and shoulders. */
    static final List<String> SHOTS = Arrays.asList("wide", "medium", "close");

    static final List<String> CAST_TYPES = Arrays.asList("person", "robot", "animal", "creature");

    /** {@code species} for each cast type. People have none. */
    static final List<String> ROBOT_KINDS = Arrays.asList("boxy", "round", "drone");
    static final List<String> ANIMALS = Arrays.asList(
            "cat", "dog", "bird", "gull", "duck", "owl", "fox", "bear", "rabbit", "frog", "fish", "octopus");
    static final List<String> CREATURES = Arrays.asList("blob", "ghost", "dragon", "alien", "monster");

    static final List<String> POSES = Arrays.asList(
            "stand", "walk", "run", "point", "wave", "jump", "sit", "row", "fall", "cheer", "think",
            "punch", "carry", "crouch", "fly", "talk");

    static final List<String> EXPRESSIONS = Arrays.asList(
            "neutral", "happy", "laugh", "angry", "surprised", "scared", "worried", "sad",
            "determined", "smug", "sleepy", "shout");

    static final List<String> HAIR = Arrays.asList(
            "short", "long", "bun", "ponytail", "curly", "spiky", "bald", "mohawk", "braids", "afro");

    static final List<String> HATS = Arrays.asList(
            "none", "cap", "beanie", "helmet", "crown", "top", "wizard", "pirate", "chef", "press", "headset");

    static final List<String> EXTRAS = Arrays.asList(
            "glasses", "beard", "moustache", "scarf", "cape", "backpack", "eyepatch", "goggles", "badge", "apron");

    static final List<String> SIZES = Arrays.asList("child", "adult", "big");

    /** Effects on one character, drawn around them ({@code ComicCast}). */
    static final List<String> CAST_FX = Arrays.asList(
            "sweat", "exclaim", "question", "dizzy", "hearts", "zzz", "anger", "glow");

    /** Effects on the whole panel ({@code ComicProps.drawFx}). */
    static final List<String> PANEL_FX = Arrays.asList(
            "speed", "impact", "splash", "sparkle", "smoke", "shake", "glow", "confetti", "bubbles",
            "embers", "wind");

    /** Objects placed on the ground line or held ({@code ComicProps}). */
    static final List<String> PROPS = Arrays.asList(
            "boat", "rowboat", "ship", "car", "bike", "tree", "rock", "crate", "chest", "door", "table",
            "chair", "computer", "phone", "book", "map", "lamp", "lantern", "sign", "flag", "rocket",
            "campfire", "tent", "trophy", "key", "sword", "shield", "potion", "coin", "ball", "clock",
            "telescope", "umbrella", "letter", "balloon", "oar", "barrel", "bench", "egg", "radio",
            "launch");

    /** Props small enough to hold: a cast member's {@code holding}. */
    static final List<String> HELD = Arrays.asList(
            "book", "phone", "map", "lantern", "key", "sword", "shield", "potion", "coin", "ball",
            "telescope", "umbrella", "letter", "balloon", "oar", "trophy", "flag", "egg", "radio");

    /** News-panel pictures ({@code ComicIcons}): flat, bold, no people. */
    static final List<String> ICONS = Arrays.asList(
            "rocket", "satellite", "planet", "moon", "telescope", "globe", "chip", "phone", "robot",
            "brain", "battery", "solar", "wind", "leaf", "storm", "sun", "snowflake", "wave", "volcano",
            "ship", "plane", "train", "car", "building", "factory", "chart-up", "chart-down", "coin",
            "bank", "cart", "ball", "trophy", "medal", "oar", "music", "film", "book", "microscope",
            "dna", "heart", "pill", "handshake", "ballot", "gavel", "flag", "calendar", "lightbulb",
            "fire", "water", "house", "paw", "game", "camera", "megaphone", "newspaper", "gear");

    static final List<String> SAY_STYLES = Arrays.asList("say", "think", "shout", "whisper", "radio");
}
