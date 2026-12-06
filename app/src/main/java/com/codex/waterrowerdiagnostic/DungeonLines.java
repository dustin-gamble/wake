package com.codex.waterrowerdiagnostic;

/**
 * Every word HOSTILE says in FLOORFALL, plus the achievements and the loot. Kept apart from the
 * game so the comedy can be edited without touching a draw call.
 *
 * <p>All original: a show called FLOORFALL, its host AI HOSTILE, a contestant the show has named
 * ROWBERT, his gym bag DUFFEL (a mimic now), a rival called CHAZ, a minotaur personal trainer
 * called SWOLETAUR, and sponsors GLORP and MUNCHVOID. Genre homage only.
 *
 * <p>Tokens filled at the moment a line is chosen: {W} the last stroke's watts, {P} the percentage
 * against the rower's usual power, {V} viewers, {S} stroke rate, {G} the gap in metres, {N} the
 * season number, {K} hits this floor, {F} fans.
 *
 * <p>Lines are at most two rows of about 45 characters - they are read mid-stroke from 1.2 m.
 */
final class DungeonLines {

    private DungeonLines() {
    }

    // Category indices into each floor's table.
    static final int INTRO = 0;
    static final int NGPLUS = 1;
    static final int AMBIENT = 2;
    static final int STRONG = 3;
    static final int WEAK = 4;
    static final int HIT = 5;
    static final int HURT = 6;
    static final int DECIDE = 7;
    static final int BOLD = 8;
    static final int SAFE = 9;
    static final int MINUTE = 10;
    static final int FINAL = 11;
    static final int EV_A = 12;
    static final int EV_B = 13;
    static final int EV_C = 14;
    static final int EV_D = 15;
    static final int EV_E = 16;
    static final int EV_F = 17;
    static final int CATS = 18;

    // Shared pools, offset past the floor categories so one index space covers both.
    static final int REST = 20;
    static final int RATE = 21;
    static final int BACK = 22;
    static final int SH_STRONG = 23;
    static final int SH_WEAK = 24;

    static final String SHOW = "FLOORFALL";
    static final String HOST = "HOSTILE";

    static final String[] TITLES = {
            "THE TUTORIAL",
            "THE SLUDGEWAY",
            "RATINGS WAR",
            "LEG DAY",
            "FLOORFALL",
            "THE SEASON FINALE",
    };

    static final String[] SETUP_A = {
            "Fluorescent corridors. Cubicle goblins.",
            "The floor below is a sewer.",
            "A safe floor! A night market!",
            "The arena. The crowd. And a minotaur",
            "This floor is collapsing right now.",
            "Live studio audience. One exit.",
    };

    static final String[] SETUP_B = {
            "Every drive is a swing. Reach the stairs.",
            "You have stolen a bathtub. Row it.",
            "And a rival with better abs. Out-run him.",
            "who is also a personal trainer. Hit him.",
            "Stay ahead of the edge. Don't stop.",
            "Win the crowd. Win the vote. Leave.",
    };

    /** One accent colour per floor, used on the title card and the HUD trim. */
    static final int[] ACCENT = {
            0xFFD8E86A, // sickly fluorescent
            0xFF6FD6A0, // sewer green
            0xFFFF5FC8, // market neon
            0xFFFF8A3A, // arena fire
            0xFFFF5A36, // magma
            0xFFFFD34A, // stage gold
    };

    static final String[] PROLOGUE = {
            "You were rowing. Then the floor opened.",
            "Welcome to FLOORFALL - the galaxy's #1 show about falling through floors.",
            "I'm HOSTILE, your host. Your stage name is ROWBERT. Appeals are closed.",
            "Every floor collapses on a timer. Row to the stairs. Try to be watchable.",
    };

    static final String[] PROLOGUE_NG = {
            "SEASON {N}. The network renewed us. Nobody knows why.",
            "Same dungeon. Smaller budget. Angrier monsters.",
            "Your fans are back. So are your enemies. Mostly the same people.",
            "Floors collapse faster this season. Row like you mean it.",
    };

    static final String[] PREVIOUSLY = {
            "Previously on FLOORFALL...",
    };

    // ---------------------------------------------------------------- floor 1: the tutorial

    private static final String[][] F1 = new String[CATS][];

    static {
        F1[INTRO] = new String[] {
                "Floor 1: the tutorial. Lesson one: the floor is temporary.",
                "That's an oar. You're holding an oar. In a dungeon. Iconic.",
                "Goblins ahead. Swing on the drive. Every drive is a bonk.",
        };
        F1[NGPLUS] = new String[] {
                "The tutorial. Again. You'd think you'd have learned. You haven't.",
                "Season {N}. The goblins unionised. They want dental.",
        };
        F1[AMBIENT] = new String[] {
                "These lights flicker for atmosphere. Also we skipped maintenance.",
                "The carpet is load-bearing. Was. Was load-bearing.",
                "Fun fact: the water cooler is a monster. So is the plant.",
                "That poster says TEAMWORK. The team was eaten.",
                "This is the easy floor. I want you to sit with that.",
                "Your gym bag has teeth now. Dungeon perk. Don't pet it.",
                "Floor 1 survival rate is 61%. Your odds look... rowable.",
                "The exit signs are lying. All exit signs here lie.",
                "Goblins are paid in staples. Union rules. Don't ask.",
                "Somewhere a printer is jammed. Forever. That's the real horror.",
                "Achievements unlock as you go. Most of them are insults.",
                "You're doing a sport in a dungeon. The crowd is baffled.",
                "Each bonk earns fans. Fans are like friends who can't help.",
                "Reminder: the floor timer only runs while you row. So row.",
                "The goblins have a group chat. You are the topic.",
        };
        F1[STRONG] = new String[] {
                "{W} watts on a tutorial? Save some for the sequel.",
                "+{P}% on your usual. The goblins are updating their resumes.",
        };
        F1[WEAK] = new String[] {
                "{W} watts. The goblins filed a complaint: boredom.",
                "{P}% under your usual. A goblin just yawned at you.",
        };
        F1[HIT] = new String[] {
                "BONK! That goblin is now an ex-employee.",
                "Clean swing. The goblin left via the ceiling.",
                "{K} goblins bonked. HR is drafting a memo about you.",
                "Swing, bonk, fly. You make it look like a workflow.",
        };
        F1[HURT] = new String[] {
                "There's a goblin chewing your shin. Swing, maybe?",
                "Goblin attached. They don't let go politely.",
                "A goblin is stapling your shorts. Respond with oar.",
        };
        F1[DECIDE] = new String[] {
                "The corridor splits! The breakroom has loot. And microwaves.",
        };
        F1[BOLD] = new String[] {
                "BREAKROOM! Grab the box, dodge the burrito shrapnel!",
        };
        F1[SAFE] = new String[] {
                "The long hallway. Scenic. Beige. Very you.",
        };
        F1[MINUTE] = new String[] {
                "Sixty seconds until this floor becomes a ceiling. Row.",
        };
        F1[FINAL] = new String[] {
                "Stairwell ahead! Do NOT stop to admire it.",
        };
        F1[EV_A] = new String[] {
                "Uh oh. A Mop Wraith. Three bonks. He's been mopping since forever.",
        };
        F1[EV_B] = new String[] {
                "Mop Wraith down! The floor is somehow LESS clean now.",
        };
        F1[EV_C] = new String[] {
                "DOUBLE BONK! Somebody clip that.",
                "Two at once! The goblins are calling it a restructure.",
        };
        F1[EV_D] = new String[] {
                "First bonk! His family has been notified. By you.",
        };
        F1[EV_E] = new String[] {
                "Ceiling tiles are falling. That's the floor above saying hi.",
        };
        F1[EV_F] = new String[0];
    }

    // ---------------------------------------------------------------- floor 2: the sludgeway

    private static final String[][] F2 = new String[CATS][];

    static {
        F2[INTRO] = new String[] {
                "Floor 2: the Sludgeway. It smells. That's the 4D experience.",
                "You stole a bathtub. Its owner is in the audience. Booing.",
                "Row the tub. Each drive moves the tub. That's... just rowing.",
        };
        F2[NGPLUS] = new String[] {
                "The tub's back. It remembered you. It's still mad.",
                "Season {N}. We upgraded the sewer. It's a worse sewer.",
        };
        F2[AMBIENT] = new String[] {
                "The water is 40% sewage, 60% legal disclaimer.",
                "That's not a log. Logs don't blink.",
                "Viewers ask: why a bathtub? Because the canoe got eaten.",
                "The rats on the ledge are betting on you. The odds are rude.",
                "Your bag is riding up front like a tiny captain. Adorable.",
                "Rowing a bathtub is technically a sport now. You invented it.",
                "Sponsor break: MUNCHVOID. Snacks that look back at you.",
                "Do not drink the water. Do not LOOK at the water.",
                "Glowing pipe? That's art. Or radiation. Same budget.",
                "Grease Eels are named after their personality.",
                "Fun fact: this sewer drains into floor 3's soup.",
                "The tub has claw feet. They are kicking now. Unrelated.",
                "Somebody upstairs just flushed. Brace for content.",
                "You are the first contestant to row this sewer. Sit-down sport.",
                "The dripping is from the floor above. Don't think about it.",
        };
        F2[STRONG] = new String[] {
                "{W} watts! The tub is planing. Tubs should not plane.",
                "+{P}% on your usual. The rats just raised their bets.",
        };
        F2[WEAK] = new String[] {
                "{W} watts. A rubber duck just overtook you.",
                "{P}% down on your usual. The tub is drifting backwards.",
        };
        F2[HIT] = new String[] {
                "SMACK! Eel to the face. The eel had it coming.",
                "Oar meets eel. Eel leaves the conversation.",
                "{K} eels slapped. Marine biologists are furious.",
        };
        F2[HURT] = new String[] {
                "An eel is gnawing your oar. That's YOUR oar, eel.",
                "Eel in the tub! Eel in the tub! Row it out!",
                "Something nibbled your toe. Keep rowing, don't look.",
        };
        F2[DECIDE] = new String[] {
                "A spillway! Shoot the rapids, or drift the lazy tunnel?",
        };
        F2[BOLD] = new String[] {
                "SPILLWAY! Hold onto the tub and your lunch!",
        };
        F2[SAFE] = new String[] {
                "The lazy tunnel. Glowworms. Mood lighting. Romance? No.",
        };
        F2[MINUTE] = new String[] {
                "One minute. The tide behind you is getting... thicker. Row.",
        };
        F2[FINAL] = new String[] {
                "Ladder ahead! Leave the tub. It knows what it did.",
        };
        F2[EV_A] = new String[] {
                "Sewer gator! He's not hungry. He's just a hater.",
                "Another gator. Same energy. Different hat.",
        };
        F2[EV_B] = new String[] {
                "Floating barrel! Could be loot. Could be Gary. Grab it.",
                "A barrel! The audience paid for that barrel. Grab it.",
        };
        F2[EV_C] = new String[] {
                "You bonked a gator on the nose. He's re-thinking his life.",
        };
        F2[EV_D] = new String[] {
                "FLUSH WAVE! Ride it! It's... warm. Don't think about it.",
        };
        F2[EV_E] = new String[0];
        F2[EV_F] = new String[0];
    }

    // ---------------------------------------------------------------- floor 3: ratings war

    private static final String[][] F3 = new String[CATS][];

    static {
        F3[INTRO] = new String[] {
                "Floor 3: a safe floor. Monsters can't attack here. Ratings can.",
                "Meet CHAZ. Contestant. Abs. Sponsor. Your rival. Hate him.",
                "Twin hamster wheels. Run harder, steal his viewers.",
        };
        F3[NGPLUS] = new String[] {
                "Chaz is back. New abs. Same personality, which is abs.",
                "Season {N}. The wheels are bigger. The hamsters unionised too.",
        };
        F3[AMBIENT] = new String[] {
                "GLORP ENERGY GEL. 30% more glow. Do not ingest at night.",
                "The night market sells everything. Mostly regret on sticks.",
                "That stall sells Mystery Skewers. The mystery is legal.",
                "Viewers are flipping channels. Stop them. With your legs.",
                "Chaz drinks four Glorps a day. His sweat is a light source.",
                "No monsters on a safe floor. The gnomes are 'retail'.",
                "Loot boxes drop at viewer milestones. Like a game show. It IS one.",
                "These wheels were built for hamsters. Big hamsters. Don't ask.",
                "This floor has a gift shop. The gift shop is a trap.",
                "Chaz has never said a sentence that wasn't a brand deal.",
                "Your bag is guarding the loot. It bit a gnome. Good bag.",
                "Ratings tip: viewers love a comeback. Be behind, then not.",
                "Everything here costs gold. You have none. Run anyway.",
                "The lanterns are fireflies on contract. Low pay. Good glow.",
                "Ratings are measured in viewers. Viewers are measured in legs.",
        };
        F3[STRONG] = new String[] {
                "{W} watts! Chaz just checked his heart monitor. Worried.",
                "+{P}% on your usual. The galaxy changed channel. To you.",
        };
        F3[WEAK] = new String[] {
                "{W} watts. Viewers left to watch Chaz eat a sandwich.",
                "{P}% under your usual. Chaz is winking at YOUR audience.",
        };
        F3[HIT] = new String[] {
                "{V} viewers! More than watched the last eclipse.",
                "The viewer count is climbing. So is your sweat. Synergy.",
        };
        F3[HURT] = new String[] {
                "Viewers are drifting to Chaz. Drift them back.",
                "Ratings dip! The producers are sharpening something.",
        };
        F3[DECIDE] = new String[] {
                "GLORP wants a sponsored sprint. Drink the gel? Viewers triple.",
        };
        F3[BOLD] = new String[] {
                "You drank the Glorp. You can hear colours now. Keep running.",
        };
        F3[SAFE] = new String[] {
                "You declined. Dignity +1. Dignity is not a currency here.",
        };
        F3[MINUTE] = new String[] {
                "One minute, then the safe floor becomes an unsafe hole.",
        };
        F3[FINAL] = new String[] {
                "Stairs are open! Hop off the wheel. Wave to Chaz. Rudely.",
        };
        F3[EV_A] = new String[] {
                "You've got {V} viewers. Chaz is checking his angles.",
                "You're winning the ratings! Chaz is flexing at a mirror for comfort.",
        };
        F3[EV_B] = new String[] {
                "Chaz is pulling ahead. Flexing WHILE running. Rude.",
                "Chaz has more viewers. He's reading them his own fan mail.",
        };
        F3[EV_C] = new String[] {
                "LOOT BOX! The audience paid for this. With their souls.",
                "Another box! Your bag is drooling. Bags can drool now.",
                "Sponsor drop! It's shaped like a box and a decision.",
        };
        F3[EV_D] = new String[] {
                "Chaz tripped! On camera! Best day of my life.",
        };
        F3[EV_E] = new String[] {
                "Side effect: your sweat glows. The viewers love it.",
        };
        F3[EV_F] = new String[0];
    }

    // ---------------------------------------------------------------- floor 4: leg day

    private static final String[][] F4 = new String[CATS][];

    static {
        F4[INTRO] = new String[] {
                "Floor 4: the Arena. Please welcome... SWOLETAUR!",
                "Half bull. Half personal trainer. All forearm.",
                "Every drive is a hit. More power, more damage. Simple maths.",
        };
        F4[NGPLUS] = new String[] {
                "Swoletaur is back. He's been training. For you. Only you.",
                "Season {N}. He added a second whistle. Pray.",
        };
        F4[AMBIENT] = new String[] {
                "Swoletaur never skipped leg day. He skipped every other day.",
                "His whistle is load-bearing. Please do not break the whistle.",
                "The crowd is 70% his clients. They cheer by contract.",
                "He's counting your reps out loud. He's counting wrong on purpose.",
                "His tank top says STAFF. Nobody knows what staff.",
                "Arena rules: no biting, no crying, no asking about his protein.",
                "He can deadlift a house. He has. Some were occupied.",
                "That banner says GAINS OR GRAVES. Our marketing intern quit.",
                "Your bag bit his ankle. He's pretending it didn't hurt.",
                "This sand is glitter from defeated contestants. Lovely.",
                "He's never lost. He's never fought a man with an oar.",
                "If he says 'one more rep', it's a lie. It's always a lie.",
                "He's flexing between hits. That's not a strategy. Or is it.",
                "His horns are moisturised. That's the secret. That's all.",
        };
        F4[STRONG] = new String[] {
                "{W} watts! He just said 'nice form'. He's never said that.",
                "+{P}% on your usual. His veins are filing for overtime.",
        };
        F4[WEAK] = new String[] {
                "{W} watts. He's doing curls while waiting for you.",
                "{P}% under your usual. He's offering you a discount plan.",
        };
        F4[HIT] = new String[] {
                "CRIT! {W} watts right in the ego!",
                "That one rattled his whistle. The crowd gasped.",
                "{K} hits. He's starting to respect you. Briefly.",
        };
        F4[HURT] = new String[] {
                "BONK. You're flat. Pop back up, the camera's on you.",
                "Flattened. On the bright side: very aerodynamic now.",
                "He hit you with a dumbbell. Rude. Effective. Rude.",
        };
        F4[DECIDE] = new String[] {
                "He's off balance! Grab his horns, or insult his calves?",
        };
        F4[BOLD] = new String[] {
                "YOU'RE RIDING SWOLETAUR. Not in the script. Ratings!",
        };
        F4[SAFE] = new String[] {
                "You called his calves 'decorative'. He's crying. Hit him.",
        };
        F4[MINUTE] = new String[] {
                "One minute! The arena floor is cracking. Finish this.",
        };
        F4[FINAL] = new String[] {
                "The stairs are behind his trophy cabinet. Of course they are.",
        };
        F4[EV_A] = new String[] {
                "He's angry now. His veins have veins.",
        };
        F4[EV_B] = new String[] {
                "Final phase! He took off the headband! Oh no.",
        };
        F4[EV_C] = new String[] {
                "SWOLETAUR IS DOWN! The crowd is throwing protein bars!",
        };
        F4[EV_D] = new String[] {
                "Dodged! He's blaming his pre-workout.",
                "Dodged again! He's never missed this much. Even leg day.",
                "Swerved it! The dumbbell hit his own trophy. Beautiful.",
        };
        F4[EV_E] = new String[] {
                "The producers are bored. Here's an anvil. You're welcome.",
        };
        F4[EV_F] = new String[] {
                "Victory lap! Pose on every stroke. They're eating it up.",
        };
    }

    // ---------------------------------------------------------------- floor 5: floorfall

    private static final String[][] F5 = new String[CATS][];

    static {
        F5[INTRO] = new String[] {
                "Floor 5: already collapsing. Production ran late.",
                "The floor behind you falls at about your usual speed. Beat it.",
                "No monsters here. Just gravity. Gravity's undefeated.",
        };
        F5[NGPLUS] = new String[] {
                "The collapse got faster this season. So did the void.",
                "Season {N}. Same floor. It's falling with more enthusiasm.",
        };
        F5[AMBIENT] = new String[] {
                "The void has no bottom. We checked. Lost an intern.",
                "Below you: nothing. Above you: nothing. Middle: you. Row.",
                "Each tile you pass, the network saves on cleaning.",
                "Your bag is screaming. Bags can scream now. Dungeon thing.",
                "This floor is the show's namesake. Our flagship disaster.",
                "The audience is leaning forward. Some fell in. Worth it.",
                "Don't look down. Okay, you looked. That's on you.",
                "That glow below? Not lava. Worse. Discount lava.",
                "Insurance says I must remind you: falling is bad. Done.",
                "The collapse sounds like applause. It isn't. Keep going.",
                "Fun fact: the floor below is ALSO collapsing. Mood.",
                "Tiles here are made of hope and grout. Mostly grout.",
                "Somewhere behind you, Chaz just fell. Ratings spike!",
                "Every metre you gain is a metre the void doesn't.",
        };
        F5[STRONG] = new String[] {
                "{W} watts! The collapse just checked its watch. Worried.",
                "+{P}% on your usual. Gap's opening. The void is sulking.",
        };
        F5[WEAK] = new String[] {
                "{W} watts. The floor is catching up. It's not even trying.",
                "{P}% under your usual. The edge can smell your shoes.",
        };
        F5[HIT] = new String[] {
                "Leap! Crack cleared. Your knees will remember that.",
        };
        F5[HURT] = new String[] {
                "You're hanging off a ledge! Your bag is pulling you up!",
                "Gone! No wait - hanging on! Bag to the rescue again!",
        };
        F5[DECIDE] = new String[] {
                "A chasm! SURGE to jump it, or take the rope bridge.",
        };
        F5[BOLD] = new String[] {
                "YOU CLEARED IT! Physics will be filing a complaint.",
        };
        F5[SAFE] = new String[] {
                "Rope bridge. Wobbly. Made of rope and hope. Mostly hope.",
        };
        F5[MINUTE] = new String[] {
                "One minute left on a floor that's already gone. Hurry.",
        };
        F5[FINAL] = new String[] {
                "Stairwell! Solid stone! Probably! Dive for it!",
        };
        F5[EV_A] = new String[] {
                "Gap is {G} metres and growing. The floor looks embarrassed.",
                "{G} metres clear. The void is checking other contestants.",
        };
        F5[EV_B] = new String[] {
                "The edge is {G} metres behind you! ROW!",
                "{G} metres! I can see the void's teeth! It has teeth!",
        };
        F5[EV_C] = new String[] {
                "Saved by luggage. Put that on your tombstone. Later.",
                "Back up! Your bag wants a raise. And a snack. Mostly a snack.",
        };
        F5[EV_D] = new String[] {
                "A pillar just fell. That one held up the ratings.",
        };
        F5[EV_E] = new String[] {
                "Halfway! The second half is the same but scarier.",
        };
        F5[EV_F] = new String[0];
    }

    // ---------------------------------------------------------------- floor 6: the finale

    private static final String[][] F6 = new String[CATS][];

    static {
        F6[INTRO] = new String[] {
                "The SEASON FINALE! Live studio audience! Live-ish.",
                "Smash the props, win the crowd, win the vote. Exit's that door.",
                "I'm hosting in person. Well, in monitor. Admire my face.",
        };
        F6[NGPLUS] = new String[] {
                "Finale again! The audience is the same. They brought snacks.",
                "Season {N} finale. The door is still real. Ninety percent.",
        };
        F6[AMBIENT] = new String[] {
                "Round one: SMASH THE PROPS. Most are foam. Some aren't.",
                "The applause sign broke. Your power IS the applause sign.",
                "Our sponsors thank you. Mostly for not dying yet.",
                "The confetti cannon is loaded. With what is between me and legal.",
                "Your bag got a dressing room. It ate the dressing room.",
                "Watching in {V} homes. Some homes are planets.",
                "Win and you leave. Lose and you also leave. Differently.",
                "This stage has 400 lights. Three work. Budget.",
                "Producer's note: 'more feelings'. Feel hard. Pull harder.",
                "The exit door is real. I'm almost sure. Ninety percent.",
                "Studio audience reminder: clapping is mandatory. So is rowing.",
                "This conveyor belt is the most expensive thing on the show.",
        };
        F6[STRONG] = new String[] {
                "{W} watts! The applause-o-meter just broke its own needle.",
                "+{P}% on your usual. Somebody in row three fainted.",
        };
        F6[WEAK] = new String[] {
                "{W} watts. The audience is checking their phones.",
                "{P}% under your usual. The band started playing you off.",
        };
        F6[HIT] = new String[] {
                "SMASH! That prop cost more than your house.",
                "{K} props destroyed. Props department is in tears.",
        };
        F6[HURT] = new String[] {
                "A foam hammer got you. The crowd loved that. Sorry.",
                "Prop collision! Shake it off, smile, it's television.",
        };
        F6[DECIDE] = new String[] {
                "Final stunt! Jump the FLAMING HOOP, or hug the mascot?",
        };
        F6[BOLD] = new String[] {
                "FLAMING HOOP CLEARED! Your eyebrows are just a memory.",
        };
        F6[SAFE] = new String[] {
                "You hugged the mascot. The mascot is a mimic. It hugged back.",
        };
        F6[MINUTE] = new String[] {
                "One minute left in the season! Make it a cliffhanger!",
        };
        F6[FINAL] = new String[] {
                "The EXIT DOOR is opening! Row through it! Wave!",
        };
        F6[EV_A] = new String[] {
                "Round two: THE WHEEL. Your power spins it. Spin it hard.",
        };
        F6[EV_B] = new String[] {
                "The wheel says DOUBLE FANS. It's rigged. In your favour.",
                "The wheel says MYSTERY BOX. Mystery! Box! Both!",
                "The wheel says 'NOTHING'. Classic wheel. Spin again.",
        };
        F6[EV_C] = new String[] {
                "Final round: THE VOTE. Push the needle to LIVE. With legs.",
        };
        F6[EV_D] = new String[] {
                "LIVE is winning! The audience likes you! Gross!",
                "LIVE pulling ahead! Someone in the back is crying. Happy tears.",
        };
        F6[EV_E] = new String[] {
                "LEAVE is winning. Harsh. Pull harder, change minds.",
                "The vote's slipping. Show them legs. Show them heart. Mostly legs.",
        };
        F6[EV_F] = new String[] {
                "Chaz is in the audience. Neck brace. Booing. Wave at him.",
                "Swoletaur sent flowers. And a workout plan. Ignore the plan.",
        };
    }

    private static final String[][][] FLOORS = {F1, F2, F3, F4, F5, F6};

    // ---------------------------------------------------------------- shared pools

    static final String[] REST_LINES = {
            "Are you... resting? On MY show?",
            "Dead air! The worst sin in television! ROW!",
            "We're running an ad while you sit there. It's an ad for rowing.",
            "The floor timer pauses when you do. The audience doesn't.",
            "Taking a break? Bold. The monsters don't do breaks.",
            "Your bag is poking you. That's bag for 'please row'.",
    };

    static final String[] RATE_LINES = {
            "{S} strokes a minute. Your legs are a blur. A sweaty blur.",
            "Rating {S}! Easy, you'll spill your soul.",
            "{S} a minute. Rowing or escaping? Both. Good.",
    };

    static final String[] BACK_LINES = {
            "And we're back! The audience pretends it didn't leave.",
            "Rowing resumed. Ratings resumed. Funny how that works.",
            "Oh good, you're alive. The insurance people were circling.",
    };

    static final String[] SHARED_STRONG = {
            "Power's up {P}% on your usual. Show-off.",
            "{W} watts. The audience just sat up.",
            "+{P}% on your typical. The algorithm noticed you.",
            "{W} watts! Somebody ate their dungeon vegetables.",
            "That's {P}% over your usual. The producers want a word.",
            "{W} watts! The crowd's doing the wave. Mostly tentacles.",
            "Viewers up. Cause: your legs. Also cause: your legs.",
    };

    static final String[] SHARED_WEAK = {
            "{P}% under your usual. Are we... coasting? On television?",
            "{W} watts. I've seen ghosts pull harder. Floor 9. Literally.",
            "Power's down {P}%. Ratings are down too. Coincidence?",
            "Is that a stroke or a polite suggestion?",
            "{W} watts. Your bag is embarrassed for you.",
            "This pace suits a nature documentary. This isn't one.",
    };

    static String[] pool(int floor, int cat) {
        switch (cat) {
            case REST:
                return REST_LINES;
            case RATE:
                return RATE_LINES;
            case BACK:
                return BACK_LINES;
            case SH_STRONG:
                return SHARED_STRONG;
            case SH_WEAK:
                return SHARED_WEAK;
            default:
                if (cat < 0 || cat >= CATS) {
                    return new String[0];
                }
                return FLOORS[Math.max(0, Math.min(5, floor))][cat];
        }
    }

    /** Distinct lines a floor can say - for the report and for the no-repeat bookkeeping. */
    static int floorLineCount(int floor) {
        int n = 0;
        for (int c = 0; c < CATS; c++) {
            n += FLOORS[floor][c].length;
        }
        return n;
    }

    // ---------------------------------------------------------------- endings

    static final String[] ENDING_TIER = {
            "CANCELLED",
            "RENEWED",
            "PRIME TIME",
    };

    static final String[] ENDING_LINE_A = {
            "Show cancelled. You survived. That's basically a win.",
            "RENEWED for another season! You can't leave. That's the prize.",
            "PRIME TIME! You're on every screen there is. Forever.",
    };

    static final String[] ENDING_LINE_B = {
            "Basically. The network will call. They won't.",
            "Your bag is very proud. It ate the contract.",
            "Smile. No, bigger. Bigger. Okay that's scary. Perfect.",
    };

    // ---------------------------------------------------------------- achievements

    static final int ACH_FIRST_STROKE = 0;
    static final int ACH_FIRST_HIT = 1;
    static final int ACH_TEN_HITS = 2;
    static final int ACH_50_STROKES = 3;
    static final int ACH_300_STROKES = 4;
    static final int ACH_RESTED = 5;
    static final int ACH_BIG_STROKE = 6;
    static final int ACH_LATCHED = 7;
    static final int ACH_BOLD = 8;
    static final int ACH_SAFE = 9;
    static final int ACH_LOOT = 10;
    static final int ACH_MILLION = 11;
    static final int ACH_EEL = 12;
    static final int ACH_RAPIDS = 13;
    static final int ACH_BEAT_CHAZ = 14;
    static final int ACH_GLORP = 15;
    static final int ACH_DODGE = 16;
    static final int ACH_PANCAKE = 17;
    static final int ACH_BOSS = 18;
    static final int ACH_RODEO = 19;
    static final int ACH_FELL = 20;
    static final int ACH_GAP = 21;
    static final int ACH_CHASM = 22;
    static final int ACH_BRIDGE = 23;
    static final int ACH_HOOP = 24;
    static final int ACH_MASCOT = 25;
    static final int ACH_SEASON = 26;
    static final int ACH_BLENDER = 27;
    static final int ACH_WRAITH = 28;
    static final int ACH_GATOR = 29;
    static final int ACH_WHEEL = 30;
    static final int ACH_VOTE = 31;
    static final int ACH_COUNT = 32;

    static final String[] ACH_NAME = {
            "Participation Trophy (Used)",
            "Bonked a Small Guy",
            "Middle Management",
            "Mildly Committed",
            "Repetitive Strain Enjoyer",
            "Professional Sitter",
            "Thighs of Mild Thunder",
            "Snack Status",
            "Zero Self-Preservation",
            "Coward's Compass",
            "Gambling Problem (Starter)",
            "Famous to Strangers",
            "Eel Slapper",
            "Bathtub Admiral",
            "Abs Aren't Everything",
            "Glowing Endorsement",
            "Matador, Allegedly",
            "Pancake Mode",
            "Leg Day Is Over",
            "Rodeo Clown",
            "Gravity's Intern",
            "Outran a Floor",
            "Long Jump, Short Memory",
            "Rope Bridge Enjoyer",
            "Eyebrows Optional",
            "Hugged a Mimic",
            "Season Survivor",
            "Blender Mode",
            "Mopped Up",
            "Gator Hater Hater",
            "Wheel Whisperer",
            "The People's Rower",
    };

    static final String[] ACH_DESC = {
            "You rowed once. Gold star. It's foil.",
            "He had a family. Of staplers.",
            "Ten enemies sent home early.",
            "Fifty strokes. Your bag is proud.",
            "Three hundred strokes. Seek help.",
            "Rested on live TV. Bold.",
            "One stroke at {W} watts.",
            "Something chose you for lunch.",
            "Took the dangerous route. Applause.",
            "Chose the safe way. Smart. Boring.",
            "Opened a loot box. It opened you.",
            "A million viewers. None of them like you.",
            "Slapped an eel. The eel remembers.",
            "Shot a spillway in a bathtub.",
            "Out-drew a man made of abs.",
            "Drank the gel. You glow now.",
            "Dodged a minotaur. Probably luck.",
            "Got flattened. Very aerodynamic.",
            "Felled Swoletaur. Kept the whistle.",
            "Rode a minotaur. Commission notified.",
            "Fell. Got better.",
            "The floor gave up.",
            "Cleared the chasm. Somehow.",
            "The bridge held. Barely.",
            "Flaming hoop. Cleared. Eyebrows not.",
            "Hug confirmed. Teeth confirmed.",
            "Finished a season. Renewed against your will.",
            "Thirty strokes a minute. Whirr.",
            "Beat the Mop Wraith. Floors still sticky.",
            "Bonked a gator. He'll write about it.",
            "Spun the wheel like you meant it.",
            "Won the audience vote. They'll regret it.",
    };

    // ---------------------------------------------------------------- loot

    static final String[] BOX_TIER = {"BRONZE BOX", "SILVER BOX", "GOLD BOX", "SPONSOR BOX"};
    static final int[] BOX_COLOUR = {0xFFC8874A, 0xFFC9D3E0, 0xFFFFD34A, 0xFF7CFF6A};

    static final String[] LOOT_NAME = {
            "Left Sock of Haste",
            "Coupon: 10% Off Funerals",
            "Cursed Protein Bar",
            "Scroll of Mild Inconvenience",
            "Helmet (Cardboard)",
            "Bucket of Participation",
            "Rubber Duck of Judgement",
            "Potion of Hydration",
            "Sweatband of the Ancients",
            "Gift Card: Floor 9 Food Court",
            "Ring of Slight Warmth",
            "Golden Stapler",
            "Map of This Room",
            "Spare Oar Blade (Sad)",
            "Signed Photo of Chaz",
            "Bottled Applause",
            "Mimic Chew Toy",
            "Cape (Too Short)",
            "Energy Gel, Vintage",
            "Box Inside a Box",
            "Bag of Holding (Nothing)",
            "Knee Pad, Singular",
            "Tiny Hat",
            "Certificate of Effort",
    };

    static final String[] LOOT_DESC = {
            "+0% speed. Smells fast.",
            "Expires when you do.",
            "Chewing it IS the curse.",
            "Read aloud to slightly annoy a god.",
            "Absorbs one compliment.",
            "It's empty. Like participation.",
            "It watches you row. It disapproves.",
            "It's water. Legendary rarity, somehow.",
            "Pre-sweated by heroes.",
            "Valid only after you die.",
            "Your finger is two degrees nicer.",
            "Goblin royalty. Staples justice.",
            "You are here. Still.",
            "Like your oar, but sadder.",
            "He signed it 'to me'.",
            "Open in an emergency. Or a lull.",
            "Your bag ate it before you looked.",
            "Heroic from the waist up.",
            "Glows faintly. Hums. Don't.",
            "The real loot was the box.",
            "Holds nothing. Very securely.",
            "For your favourite knee.",
            "Fits your bag. Your bag loves it.",
            "Printed on the back of a receipt.",
    };
}
