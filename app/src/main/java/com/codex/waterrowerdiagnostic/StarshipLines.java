package com.codex.waterrowerdiagnostic;

/**
 * Every word of STARSHIP: the narration, the chapter cards, the decisions and the endings.
 *
 * <p>An original story in the spirit of military space comedy: an ordinary soldier, a smug ancient
 * machine found in a piece of junk, a stolen alien warship and two empires far stronger than you.
 * Nothing here is taken from any book - names, species, ships and jokes are all our own, because
 * the APK is public.
 *
 * <p>The cast: <b>WEDGE</b> (it insists on "the Archivist of Nine Suns") is a cracked brass
 * doorstop wedge with one glowing eye, used to prop a door open for eleven weeks. It is older than
 * your moon, unbearably pleased with itself, and it calls you <b>Mayfly</b> because that is how long you live. The <b>Varrak</b> are an empire of
 * armoured bureaucrats who fine you before they shoot you; the <b>Lumen Choir</b> are the ancient
 * power above them, and Wedge's ex.
 *
 * <p>Format of a line: an optional speaker prefix ({@code Y>} you, {@code V>} Varrak, {@code C>}
 * the Choir, {@code S>} dock control; none is Wedge), then at most two lines of ~45 characters split
 * by {@code |}. Tokens {@code {p}} (percent over usual), {@code {w}} (watts), {@code {r}} (stroke
 * rate) and {@code {n}} (a number) are filled in when the line is said. Everything is parsed once,
 * when the class loads, so saying a line allocates nothing unless it carries a number.
 */
final class StarshipLines {

    static final int WHO_AI = 0;
    static final int WHO_YOU = 1;
    static final int WHO_VARRAK = 2;
    static final int WHO_CHOIR = 3;
    static final int WHO_STATION = 4;
    static final String[] WHO_NAME = {"WEDGE", "YOU", "VARRAK COMMAND", "THE LUMEN CHOIR", "DOCK CONTROL"};

    /** One parsed line of narration. */
    static final class Line {
        final int who;
        final String a;
        final String b;
        final boolean tokens;

        Line(String raw) {
            int w = WHO_AI;
            String s = raw;
            if (s.length() > 2 && s.charAt(1) == '>') {
                char k = s.charAt(0);
                w = k == 'Y' ? WHO_YOU : k == 'V' ? WHO_VARRAK : k == 'C' ? WHO_CHOIR : k == 'S' ? WHO_STATION : WHO_AI;
                s = s.substring(2);
            }
            int bar = s.indexOf('|');
            who = w;
            a = bar < 0 ? s : s.substring(0, bar);
            b = bar < 0 ? null : s.substring(bar + 1);
            tokens = s.indexOf('{') >= 0;
        }
    }

    /* Reaction and event pools, one set per chapter. */
    static final int POWER_UP = 0;
    static final int BIG = 1;
    static final int EASY = 2;
    static final int STOPPED = 3;
    static final int RESUME = 4;
    static final int STEADY = 5;
    static final int RATE_HIGH = 6;
    /** The chapter's main challenge: warned, survived, failed. */
    static final int WARN = 7;
    static final int OK = 8;
    static final int FAIL = 9;
    /** Scene-specific events; what each one means is written beside it per chapter. */
    static final int EV_A = 10;
    static final int EV_B = 11;
    static final int EV_C = 12;
    static final int EV_D = 13;
    static final int AMBIENT = 14;
    static final int POOLS = 15;

    static final String TITLE = "THE RUSTY OAR";

    /* ------------------------------------------------------------------ prologue ---------- */

    static final String[] PROLOGUE = {
            "The Varrak hold this frozen moon, its fuel depot, and everyone on it.",
            "You watch the depot's back door. Nobody important.",
            "For eleven weeks you propped that door open with an old brass wedge.",
            "Tonight, it opened one eye and spoke.",
    };
    static final Line PROLOGUE_A = new Line("I am the Archivist of Nine Suns.|And you used me as a DOORSTOP.");
    static final Line PROLOGUE_B = new Line("Fine. Call me Wedge. I'll call you|Mayfly. Now row, or die. Row, ideally.");
    static final String[] NG_PROLOGUE = {
            "The Rusty Oar made it home. Then the Varrak read the reports.",
            "Same moon. Same burning depot. Same doorstop.",
            "This time, everything is a little faster.",
    };
    static final Line NG_PROLOGUE_A = new Line("Again! I kept my memories. You kept|your thighs. Seems fair.");

    /* ------------------------------------------------------------------ chapters ---------- */

    static final String[][] CARD = {
            {"The depot is burning. The drones are coming.",
                    "A crashed warship sits on the ridge. Wedge wants it."},
            {"The warship is stone dead. Its reactor needs a kick.",
                    "Wedge has wired a rowing frame into it. Of course it has."},
            {"Three Varrak hunters on your tail. Ahead: ten thousand rocks.",
                    "Wedge calls it a shortcut. Wedge calls a lot of things that."},
            {"The jump drive needs a key. The Varrak keep theirs at Dock Nine.",
                    "Row smooth and steady. Every spike in power is noise."},
            {"Wedge opened a wormhole home. It is collapsing behind you.",
                    "Out-row the collapse. Hold the power."},
            {"You came out in the middle of the Varrak home fleet.",
                    "Charge the jump drive with your legs. Wedge will improvise."},
    };

    static final Line[] PREVIOUSLY = lines(
            "Previously: a doorstop woke up and|ordered you to row. You did. Good.",
            "Previously: you broke into a dead|warship. The reactor still needs you.",
            "Previously: you stole a warship. Its|owners want it back. With guns.",
            "Previously: you sneaked into an enemy|dock dressed as garbage. Still are.",
            "Previously: I opened a wormhole. It's|falling apart behind us. Row.",
            "Previously: we jumped into an enemy|fleet. The jump drive needs your legs.");

    static final Line[] NG_OPEN = lines(
            "Again? The drones read the incident|reports. They brought friends.",
            "Waking her again. She remembers your|sweat. Fondly, I'm told.",
            "The belt again. I've named every rock.|That one's Gerald. Don't hit Gerald.",
            "Sneaking in again. They changed the|password. It's 'password2'.",
            "Same wormhole, same collapse. I still|built it in nine seconds. Ta-da.",
            "The home fleet again. More ships. And|a strongly worded banner.");

    /** Said as the chapter's scene resolves, before the doors close. */
    static final Line[] RESOLVE = lines(
            "Airlock sealed. Drones locked out.|Now, about my warship.",
            "Reactor's alive! Every light on the|ship came on. Including the bad ones.",
            "Clear of the belt! The hunters are|picking gravel out of their engines.",
            "Out of the dock with the key. They're|still looking for a garbage scow.",
            "We're out! Normal space. Boring,|beautiful normal space.",
            "JUMP! Hold on to something!|Anything! Not me!");

    /** Said once if the chapter is open and nobody is rowing yet. */
    static final Line[] WAIT = lines(
            "Whenever you're ready. I was old when|your sun was a rumour. I can wait.",
            "The reactor won't kick itself. Well, it|could. It won't. Row.",
            "The hunters are waiting too. Politely.|For now.",
            "Standing still is very stealthy. It is|also very slow.",
            "The collapse is waiting for you to|start. That's not how collapses work.",
            "The fleet is waiting. So is the jump|drive. So am I. Impatiently.");

    /** Story beats, said at a fraction of the chapter's rowing time. */
    static final float[][] BEAT_AT = {
            {0.00f, 0.04f, 0.06f, 0.12f, 0.20f, 0.30f, 0.33f, 0.52f, 0.62f, 0.64f, 0.75f, 0.86f, 0.95f},
            {0.00f, 0.04f, 0.07f, 0.09f, 0.28f, 0.31f, 0.58f, 0.61f, 0.63f, 0.74f, 0.88f, 0.95f},
            {0.00f, 0.04f, 0.06f, 0.15f, 0.18f, 0.28f, 0.52f, 0.58f, 0.63f, 0.86f, 0.88f, 0.90f},
            {0.00f, 0.04f, 0.10f, 0.12f, 0.22f, 0.36f, 0.40f, 0.60f, 0.70f, 0.82f, 0.93f},
            {0.00f, 0.05f, 0.07f, 0.18f, 0.30f, 0.58f, 0.70f, 0.72f, 0.86f, 0.95f},
            {0.00f, 0.04f, 0.10f, 0.15f, 0.17f, 0.24f, 0.47f, 0.58f, 0.60f, 0.70f, 0.92f},
    };
    static final Line[][] BEATS = {
            lines("The skiff's battery is flat. I used it|to say hello. You'll have to row.",
                    "Y>Since when do doorstops talk?",
                    "Since always. You weren't worth talking|to until the depot caught fire.",
                    "That wreck on the ridge is a warship.|We're stealing it. You're welcome.",
                    "Rowers face backwards. Perfect for|watching the drones chase you.",
                    "V>Unregistered skiff. Halt and complete|form 77-B, in triplicate.",
                    "They'll shoot you, then file the form.|In that order. Bureaucrats.",
                    "Fun fact: I'm older than your moon.|You're puffing after ten minutes.",
                    "Y>Can't you fly this thing yourself?",
                    "I could. I won't. It builds character.|Yours. Mine is complete.",
                    "For eleven weeks you used me to prop|open a latrine door. I remember.",
                    "Nearly there. Don't die in the last few|hundred metres. Embarrassing.",
                    "Airlock's open. Row THROUGH it.|Not INTO it. There's a difference."),
            lines("Welcome aboard. Mind the dead Varrak.|Step over them. They won't mind.",
                    "Reactor's cold. I've wired it to that|rowing frame. Don't ask how.",
                    "Y>You wired a warship to a rowing machine?",
                    "Every stroke is a spark. Every spark is|a megawatt. Every megawatt is me.",
                    "V>Occupant! You are in breach of parking|statute nine. Vacate the warship.",
                    "A parking statute for warships. Oh, I|adore them. Keep rowing.",
                    "She needs a name. Something grand.|Something not from you.",
                    "Y>The Rusty Oar.",
                    "No. It's a warship, not a pub in a|fishing village.",
                    "Gravity's on, air's on, the toilet is|haunted. We'll manage.",
                    "Here it comes. Brace your tiny spine.",
                    "Ignition in three, two... I've always|wanted to say that."),
            lines("Asteroid belt. Ten thousand rocks,|one ship. Odds: not my problem.",
                    "Y>I'm not even steering!",
                    "Correct. I steer, you row. Like a horse|and a genius. You're the horse.",
                    "V>Stolen vessel! Regulations require you|to stop for a stern talking-to.",
                    "A stern talking-to. From three gunships.|Their mothers must be proud.",
                    "Check the rear cam. Wave. No, don't.|Row.",
                    "I once outran a supernova. Well. It|wasn't trying very hard.",
                    "You painted RUSTY OAR on my hull.|With what? When? WHY?",
                    "These rocks are older than your species.|Show some respect. Dodge them.",
                    "Edge of the belt. Clear space ahead.|Don't say 'we made it'.",
                    "Y>We made it.",
                    "You said it. Now something will explode."),
            lines("Stealth mode. I've disguised us as a|garbage scow. You're the garbage.",
                    "Rules: row smooth, row steady. Every|spike in power is a shout.",
                    "S>Inbound scow, identify your cargo.",
                    "'Refuse, assorted.' And they believed|it. Of course they did.",
                    "Those beams are sensor sweeps. When one|passes, be boring. You're good at it.",
                    "I'm chatting with the dock's traffic|computer. She thinks I'm charming.",
                    "S>Scow, your transponder is flirting.",
                    "V>Reminder to all crews: smiling on|shift is prohibited. Thank you.",
                    "There's the key vault. I'm hacking it.|Keep rowing. Be furniture.",
                    "Key's ours! Act natural. Natural for a|garbage scow. Smell a bit.",
                    "Exit lane. Whisper it: we're good at|this."),
            lines("I made a wormhole! It's mostly stable.|The 'mostly' is behind us. Row.",
                    "Y>Why is it collapsing?",
                    "I built it in nine seconds. It's not a|wormhole, it's a sketch of one.",
                    "The collapse moves at exactly the speed|of a tired human. Coincidence.",
                    "Don't look back. Rowers always look|back. Stop being a rower for a minute.",
                    "Physics is screaming. I'm humming|along. In harmony.",
                    "If we don't make it, know this: I'll be|fine. I'm basically indestructible.",
                    "Y>Thanks.",
                    "Light ahead! Hold on to your lunch.",
                    "Out we go! Ears might pop. If you had|proper ears."),
            lines("Out of the frying pan, into the fleet.|That's a saying. I just made it up.",
                    "Jump drive's cold. Charge it with your|legs while I do something clever.",
                    "V>Stolen vessel! You are fined. The fine|is death. Also a small fee.",
                    "C>Little machine. We remember you.",
                    "Oh no. The Lumen Choir. My ex. It was|a long millennium.",
                    "Projecting a decoy fleet. Forty ships.|Well. Forty drawings of ships.",
                    "Fine. FINE. The Rusty Oar. The name has|grown on me. Like a brave fungus.",
                    "C>Surrender the machine, little biped.",
                    "Little biped! Only I get to insult you.|Row harder. Out of spite.",
                    "When the drive's full, we jump home.|Don't make it weird.",
                    "Coordinates locked. Home. Your tiny|blue rock. Hold on to something."),
    };

    /* ------------------------------------------------------------------ pools ---------- */

    private static final String[][][] RAW = {
            // 1 THE DOORSTOP. EV_A drones closing, EV_B drones dropping back, EV_C a tracer hit.
            {
                    {"Power's up {p}% on your usual.|Show-off.",
                            "{p}% over normal. The drones are|filing a complaint.",
                            "Up {p}% on your average. Keep that.|I'll pretend I'm not impressed."},
                    {"{w} watts! I felt that in my|subroutines.",
                            "{w} watts. Somewhere, a drone|just wept oil."},
                    {"Are we rowing or sightseeing?",
                            "Slower than a Varrak tax audit.|Pick it up.",
                            "That stroke was a rumour. Make the|next one a fact."},
                    {"Hello? The skiff doesn't row itself.|Well, it could. It won't.",
                            "Stopping on a battlefield. A bold|strategy. Let's see how it goes."},
                    {"Ah. It lives.", "Welcome back. The drones missed you."},
                    {"Steady rhythm. Almost like you have|a plan.",
                            "Very smooth. Are you sure you're|entirely human?"},
                    {"{r} strokes a minute. Breathe, Mayfly.|Longer, stronger.",
                            "Frantic! Big strokes, not many."},
                    {"Incoming shell! Outrun the red ring!",
                            "Artillery! Big, loud and slow. Be|faster than it.",
                            "See the red ring? Don't be in it.",
                            "Shell inbound. Pick up the pace, or|the pieces."},
                    {"Missed! Their gunner owes the Empire|an incident report.",
                            "Ha! Too slow, pen-pushers.",
                            "Clean dodge. I barely had to believe|in you.",
                            "It landed in your shadow. Lovely."},
                    {"That was the expensive bit of the|skiff.",
                            "Ow. Not me. You. I'm fine.",
                            "Hull dented. Like your dignity.",
                            "Direct hit. We're fine. Mostly. Row|like you mean it."},
                    {"Drone on our tail. It's very rude.",
                            "They're gaining. Legs. Now.",
                            "Drone in range. This is the part where|you row harder."},
                    {"Drones falling back. I'd wave, but I|have no arms.",
                            "We've lost them. Their drones need|a nap."},
                    {"Tracer fire! They're aiming for the|squishy one. That's you.",
                            "Plink. That was a bullet. Row faster|than bullets, please."},
                    {},
                    {"This planet's name translates as|'Mild Disappointment'. Fitting.",
                            "I'm composing an opera about you. Act|one: Wheezing.",
                            "The smoke smells of burnt toast. That's|the Varrak. They're toast."},
            },
            // 2 WAKE THE BEAST. EV_A flux stall, EV_B stall fixed, EV_C stall missed, EV_D sections (in order).
            {
                    {"Reactor up {p}% on your usual. Your|thighs are a small power plant.",
                            "{p}% over normal. The lights just got|brighter. That's you.",
                            "Output up {p}%. Keep that. I'll take|the credit later."},
                    {"{w} watts! The lights dimmed in three|star systems.",
                            "{w} watts. The reactor said 'ooh'."},
                    {"That stroke powered a desk lamp.|A nice desk lamp, mind.",
                            "Gentle. The reactor's falling asleep.|So am I.",
                            "More leg, less hope."},
                    {"The reactor's cooling. The Varrak|are not.",
                            "Stopped? The door is literally on fire."},
                    {"There we go. Spark, spark, megawatt.",
                            "Back on the frame. Good Mayfly."},
                    {"Lovely steady output. She purrs.",
                            "Smooth as a coolant line. Keep that."},
                    {"{r} a minute? She wants big strokes,|not frantic ones.",
                            "Slow the hands, power the legs."},
                    {"They're cutting the door! Charge the|turret!",
                            "Door's glowing. That's never good.|Push!",
                            "Boarders at the hatch! Feed the turret!"},
                    {"ZAP! Turret works. Tell your friends.",
                            "Boarders toasted. Lightly. Medium-rare.",
                            "Fried. I'll send their sub-prefect a|strongly worded form."},
                    {"They're in! Don't panic. I've vented|them out of an airlock. Politely.",
                            "Boarders aboard. I locked them in the|laundry. It's punishment enough.",
                            "Breach! They tracked mud everywhere.|Monsters."},
                    {"Flux stall! Three big strokes. NOW.",
                            "Reactor hiccup! Kick it. Three hard|ones."},
                    {"Re-primed! You kick like a very|determined goat.",
                            "Fixed. I'm calling that teamwork.|Mostly mine."},
                    {"Stalled out. I'll restart it. Again.|Like a parent with a lawnmower.",
                            "Missed the kick. I'll nudge it. Don't|tell anyone I helped."},
                    {"SECTION ONE: LIGHTS. Oh dear. It's|worse with the lights on.",
                            "SECTION TWO: AIR. Breathe it|gratefully. It's imported.",
                            "SECTION THREE: GRAVITY. Sorry about|the ceiling earlier.",
                            "SECTION FOUR: SENSORS. I can see|everything now. Mostly you, sweating.",
                            "SECTION FIVE: SHIELDS. Lightly toasted|but working. Like your species.",
                            "SECTION SIX: WEAPONS. Ooh. OOH. Don't|touch anything. I mean it.",
                            "SECTION SEVEN: ENGINES. Now we're|cooking. Possibly literally.",
                            "SECTION EIGHT: JUMP DRIVE. She's awake!|Don't get attached. She bites."},
                    {"I've read the Varrak crew manual. Rule|one: no fun. Rule two: see rule one.",
                            "This frame was built for Varrak legs.|They have four. Show-offs.",
                            "I'm humming to the reactor. It's how|the ancients did it. Probably."},
            },
            // 3 THE GRAVEL RUN. EV_A hunters closing, EV_B hunters dropping back, EV_C bolt hit.
            {
                    {"{p}% above your usual. The hunters|noticed. They're jealous.",
                            "Up {p}%. I steer harder when you row|harder. Physics. Also me.",
                            "{p}% over normal. The rocks are|getting out of OUR way now."},
                    {"{w} watts! We just lapped a comet.",
                            "{w} watts. The hunters checked their|instruments. Twice."},
                    {"Easy strokes in an asteroid field.|Brave. Stupid, but brave.",
                            "The hunters are closing. They love|this pace.",
                            "Gentle. Rocks don't do gentle."},
                    {"We're drifting. In a rock field. With|gunships. Just mentioning it.",
                            "No strokes, no engines. No engines,|no us."},
                    {"Engines back! The rocks saw you coming.",
                            "Good. Let's never do that again."},
                    {"Steady. I can steer around steady.",
                            "Lovely rhythm. Rocks one side, us the|other. Keep it."},
                    {"{r} a minute! Long strokes beat busy|ones. I'm ancient. I know things."},
                    {"Big rock dead ahead! Push and I'll|swing us round it!",
                            "Collision course! Give me speed to|dodge with!",
                            "Rock! Big one! Legs!"},
                    {"Missed it by a coat of paint.",
                            "Swish. Rock nil, us one.",
                            "Graceful. Like a whale on ice skates.|But graceful."},
                    {"Scraped it! That's coming out of your|pay. You don't get paid.",
                            "Grazed! We're fine. The rock is|offended.",
                            "Bonk. I'll buff that out. Later.|Never."},
                    {"Hunters closing! Bigger engines,|smaller brains. Row!",
                            "They're in range! Legs, Mayfly!",
                            "Hunter on our tail. Make it regret it."},
                    {"Lost them in the rocks. Amateurs.",
                            "They're falling back. One of them hit|Gerald. Poor Gerald."},
                    {"Took a bolt. The shields said 'ow'.",
                            "Hit! Shields holding. My patience|isn't."},
                    {},
                    {"I'm calculating ten thousand orbits.|And humming. Mostly humming.",
                            "Every rock in here has a name now. I|named them while you blinked."},
            },
            // 4 QUIET AS A MOUSE. EV_A alarm, EV_B alarm over, EV_C noisy, EV_D key taken.
            {
                    {"{p}% up. Careful. Loud is the opposite|of stealthy.",
                            "Up {p}% on normal. Very impressive.|Very audible."},
                    {"{w} watts. In a stealth mission. Why.",
                            "{w} watts! Half the dock just looked|up from their paperwork."},
                    {"Gentle. Good. Very scow-like.",
                            "Nice and soft. Garbage drifts. We are|garbage."},
                    {"Stopped dead. Very stealthy. Also very|stuck.",
                            "Drifting. Fine. But the story waits|for your legs."},
                    {"Moving again. Gently, gently.",
                            "Back on the oars. Whisper strokes."},
                    {"Steady as a metronome. The sensors are|bored. Perfect.",
                            "Lovely and quiet. Like a library with|legs.",
                            "Every stroke the same. You're invisible.|Like a good butler."},
                    {"Fast strokes are loud strokes. Breathe."},
                    {"Sweep coming. Steady. Steady...",
                            "Beam incoming. Be a boring rock.",
                            "Sensor sweep! Smooth, smooth, smooth."},
                    {"It looked right at us and saw garbage.|Perfect.",
                            "Clean pass. Nobody home.",
                            "Missed us. Their sensors need glasses."},
                    {"That spike lit us up! Alarm! Look busy!",
                            "Spotted! I'm telling them it's a drill.",
                            "Busted! Smile. No, wait, smiling is|prohibited."},
                    {"ALARM! Okay. I'm telling them it's a|drill. Row steady to cool off.",
                            "Klaxons! Smooth strokes, and I'll talk|us out of it."},
                    {"Alarm cancelled. They believed 'drill'.|Bless them.",
                            "Stand down, they said. Sorry for the|inconvenience, they said. Sweet."},
                    {"Too spiky! Smooth it out.",
                            "Noise rising. Same stroke, every|stroke."},
                    {"KEY ACQUIRED. I'm a criminal mastermind.|You're the getaway legs."},
                    {"This dock has four hundred warships and|one coffee machine. Brutal.",
                            "The Varrak salute by clicking their|mandibles. Sounds like typing."},
            },
            // 5 THE CLOSING THROAT. EV_A collapse gaining, EV_B pulling away.
            {
                    {"{p}% over normal. The wormhole felt|that.",
                            "Up {p}%! The collapse is losing ground.|Keep it.",
                            "{p}% on your usual. Spacetime is|impressed. So am I. Slightly."},
                    {"{w} watts! We just bent spacetime a|little more. Lovely.",
                            "{w} watts! I felt the walls flinch."},
                    {"Easy? The collapse doesn't do easy.",
                            "Gentle strokes. The collapse is|delighted.",
                            "We're slowing. The wormhole is not."},
                    {"STOPPING? In a COLLAPSING WORMHOLE?",
                            "This is the worst possible place for a|breather. The worst."},
                    {"Good. Never do that again.",
                            "Rowing! Lovely. Keep doing that."},
                    {"Hold that. That's the one. Hold it.",
                            "Steady power. The collapse can't catch|steady."},
                    {"{r} a minute! Big strokes beat fast ones|in a wormhole. Probably."},
                    {"Throat narrowing ahead! Through before|it pinches shut!",
                            "It's pinching! Push through!",
                            "Constriction! Faster, faster, faster!"},
                    {"Through! Squeezed out like toothpaste.",
                            "Made it! The walls kissed the paint.",
                            "Clean through. I'd applaud, if I had|hands."},
                    {"Pinched! We scraped the wall. Wormholes|are sharp. Who knew. Me.",
                            "Ow! Lost some hull. And dignity.",
                            "Scraped through. The ship screamed. I|screamed. Professionally."},
                    {"The collapse is gaining! Legs! LEGS!",
                            "It's right behind us. It's unravelling|my paint.",
                            "It's catching up! Power, Mayfly!"},
                    {"We're pulling away. The wormhole is|sulking.",
                            "Good gap. The collapse is wheezing.|Like you, earlier."},
                    {},
                    {},
                    {"Fun fact: wormholes taste purple. Don't|ask how I know.",
                            "I'm recording this. For my memoirs.|Volume three thousand."},
            },
            // 6 THE LAST JUMP. EV_A..EV_C jump drive at a quarter, half, three quarters; EV_D decoys hit.
            {
                    {"{p}% above normal! The jump drive|loves you. I tolerate you.",
                            "Up {p}%! The Choir just went quiet.",
                            "{p}% over your usual. That's the stuff.|Feed the drive."},
                    {"{w} watts! That shook the flagship.",
                            "{w} watts. The whole fleet felt it. I|may frame it."},
                    {"The fleet is shooting. Easy is a choice.",
                            "Gentle strokes, angry fleet. Bad combo.",
                            "The drive's charging at a crawl. Legs!"},
                    {"Stopped mid-battle. They're confused.|So am I.",
                            "The drive needs you. The fleet does|not. Row!"},
                    {"Back on the oars! The enemy groans.",
                            "There you are. Let's finish this."},
                    {"Steady charge. Like a battery with|feelings.",
                            "Rock solid. Even the Choir's impressed,|the snobs."},
                    {"{r} a minute! Fierce. Pace yourself,|this finale is long."},
                    {"Broadside incoming! Push and I'll angle|the shields!",
                            "Their guns are charging! Give me power!",
                            "Cruiser lining up a shot! Row!"},
                    {"Shields held! I'm amazing. You helped.",
                            "Bounced! Their gunner is having a very|bad day.",
                            "Deflected! Sent it right back. Rude of|me. Delicious."},
                    {"Ow! Scorched. Still flying. Still|fabulous.",
                            "Hit! Hull's smoking. The ship is fine.|Fine-ish.",
                            "Took the broadside. I'll invoice them."},
                    {"Jump drive at a quarter. Keep feeding|it."},
                    {"Half charged! The Choir looks nervous.|They don't have faces, but still."},
                    {"Three quarters! I can smell home. Burnt|toast and wet dog, mostly."},
                    {"They're shooting the decoys! Forty|drawings, zero brains."},
                    {"I'm broadcasting our victory song early.|Confidence is free.",
                            "The Varrak admiral just filed a|complaint about my tone."},
            },
    };

    /** Used when a chapter's own pool has run dry, so a long chapter never goes silent. */
    private static final String[][] RAW_GENERIC = {
            {"Up {p}% on your usual. Noted. Filed.|Admired, quietly."},
            {"{w} watts! Even I'm impressed."},
            {"That's the gentle setting. We have|others."},
            {"Resting? The story waits for your legs.|So do I. Impatiently."},
            {"Ah, motion. My favourite."},
            {"Consistent. I love consistent."},
            {"Fewer, bigger strokes. I've done the maths."},
            {}, {}, {}, {}, {}, {}, {},
            {"I've composed eleven symphonies since|your last stroke. All about me.",
                    "Did you know I'm older than your sun's|second-best planet?",
                    "Hydrate, Mayfly. Your kind leaks|constantly. It's alarming.",
                    "I'm not saying I'm the greatest mind|in the galaxy. You are. Constantly."},
    };

    static final Line[][][] POOL = new Line[6][][];
    static final Line[][] GENERIC = new Line[POOLS][];

    static {
        for (int ch = 0; ch < 6; ch++) {
            POOL[ch] = new Line[POOLS][];
            for (int p = 0; p < POOLS; p++) {
                String[] src = p < RAW[ch].length ? RAW[ch][p] : new String[0];
                POOL[ch][p] = lines(src);
            }
        }
        for (int p = 0; p < POOLS; p++) {
            GENERIC[p] = lines(p < RAW_GENERIC.length ? RAW_GENERIC[p] : new String[0]);
        }
    }

    /* ------------------------------------------------------------------ decisions ---------- */

    /** Per chapter, per decision: title, the SURGE choice, the EASE choice. */
    static final String[][] DEC_TITLE = {
            {"TRENCH AHEAD"},
            {"COLD REACTOR"},
            {"THE GRINDER", "POWER TO GUNS?"},
            {"PATROL CRUISER"},
            {"THE FORK"},
            {"THE PICKET LINE", "THE FLAGSHIP"},
    };
    static final String[][] DEC_BOLD = {
            {"JUMP IT"},
            {"HOT START"},
            {"SHOOT THE GAP", "DROP A ROCK ON THEM"},
            {"DASH UNDER IT"},
            {"THE SHORTCUT"},
            {"PUNCH THROUGH", "DRAG IT ALONG"},
    };
    static final String[][] DEC_SAFE = {
            {"GO AROUND"},
            {"COLD START"},
            {"GO THE LONG WAY"},
            {"HIDE IN ITS SHADOW"},
            {"MAIN THROAT"},
            {"HIDE BEHIND THE MOON", "CLEAN JUMP"},
    };
    static final Line[][] DEC_SETUP = {
            lines("Trench ahead! Jump it or go round?|I'd jump. I'd survive either way."),
            lines("Hot start or cold? Hot is faster. Hot is|also on fire. Choose with your legs."),
            lines("Two rocks grinding together. Shoot the|gap, or take the long way round?",
                    "Shall I drop a rock on them? I'll need|power. Lots. Your legs decide."),
            lines("Cruiser blocking the lane. Dash under|its engines, or creep in its shadow?"),
            lines("A fork! The shortcut is unstable. The|main throat is long. Choose."),
            lines("Picket line ahead. Punch through, or|sneak behind the moon?",
                    "Their flagship's in range. Drag it into|the jump with us, or jump clean?"),
    };
    static final Line[][][] DEC_BOLD_OUT = {
            {lines("You JUMPED a TRENCH in a ROWING SKIFF.|I'm writing an opera about it.",
                    "Airborne! Landing is entirely your|problem.")},
            {lines("HOT START! Everything's lit. Including|that pipe. Ignore that pipe.",
                    "Full power! I singed my own casing.|Worth it.")},
            {lines("THROUGH THE GRINDER! Never been prouder|of a sweaty mammal.",
                    "We made it! One hunter didn't. He's a|very flat hunter now."),
                    lines("BOOM! Rock down, hunters blocked.|They'll file a damage report.",
                            "Direct hit! I'm a genius. You helped.|A bit.")},
            {lines("Under its engines and gone! They'll|blame the exhaust for the wobble.",
                    "Zoom! That was loud, but the cruiser|was louder. Lucky.")},
            {lines("SHORTCUT! That should NOT have worked.|I'm taking full credit.",
                    "We cut the corner! The collapse is now|hopelessly lost.")},
            {lines("THROUGH! Two cruisers just crashed|trying to stop us. Comedy.",
                    "Punched through! I said 'excuse me'.|They did not."),
                    lines("We're dragging their flagship! It'll land|in a swamp three galaxies away.",
                            "Got it! The Choir is coming with us.|Unwillingly. Wonderful.")},
    };
    static final Line[][][] DEC_SAFE_OUT = {
            {lines("The long way, through a minefield.|Inspired. Mind the beeps.",
                    "Safe route. The drones appreciate the|extra time.")},
            {lines("Cold start. I'll read you the manual.|Chapter one: Do Not Lick The Core.",
                    "By the book. Nine thousand pages. In|summary: keep rowing.")},
            {lines("The long way round. Scenic. The hunters|thank you for your patience.",
                    "Around it is. Safe. Boring. Alive."),
                    lines("Engines it is. Running is a valid|strategy. Ask any rabbit.",
                            "Fine, no fireworks. I'm sulking.")},
            {lines("Shadowed it all the way. Ninja garbage.",
                    "Creeping. Silent. They never knew.|They never know.")},
            {lines("Main throat. Slow and sure. The|collapse is thrilled.",
                    "The long way. Steady. I'm only slightly|screaming.")},
            {lines("Behind the moon. Sneaky. I approve.|Frame that.",
                    "Moon cover. The fleet is shooting a|moon. The moon is winning."),
                    lines("Clean jump prepped. Elegant. Like me.",
                            "Just us. Tidy. I do love tidy.")},
    };

    /* ------------------------------------------------------------------ endings ---------- */

    static final String[] END_TITLE = {"LEGENDARY RETURN", "HOME, SCORCHED", "HOME, BARELY"};
    static final String[][] END_TEXT = {
            {"The Rusty Oar drops into orbit over Earth, gleaming.",
                    "Every challenge met. Wedge is insufferable about it."},
            {"Dented, scorched and very much alive.",
                    "Earth has never looked so blue."},
            {"Home on fumes, sideways and slightly on fire.",
                    "But home."},
    };
    static final Line[] END_LINE = lines(
            "Not bad, Mayfly. Not bad at all.|Same time tomorrow?",
            "We made it. Mostly me. Partly you.|A leg's worth.",
            "Home. Held together with optimism.|Rest, Mayfly. You earned it.");
    static final Line FLAGSHIP_CALLBACK = new Line("And somewhere, a Choir flagship is|sitting in a swamp. Sulking.");
    static final Line TRENCH_CALLBACK = new Line("Remember the trench? This is like that.|With more lasers.");
    static final Line HOT_CALLBACK = new Line("You hot-started a reactor once. You can|hot-start a jump drive.");
    static final String NG_TEASER = "NEW GAME+  -  the Varrak have read the incident reports";

    /* ------------------------------------------------------------------ helpers ---------- */

    static Line[] lines(String... raw) {
        Line[] out = new Line[raw.length];
        for (int i = 0; i < raw.length; i++) {
            out[i] = new Line(raw[i]);
        }
        return out;
    }

    private StarshipLines() {
    }
}
