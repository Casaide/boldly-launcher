// The gallery: things to try. Each one has what you'd ask your agent, and
// either the files themselves (Open with Boldly shows what would change,
// then Try it or Not now) or, for what already comes with Boldly, where to
// find it. Keep the files the same as the docs' recipes.

export const tryThese = [
  {
    id: 'coin',
    title: 'Toss a coin',
    ask: 'A button that tosses a coin and tells me heads or tails.',
    where: "Hold home, tap What Boldly can do, and it's under Yours.",
    hue: '#7B5CE6',
    files: {
      'routines/coin.cue': ['subroutine', 'title "Toss a coin"\nside = rand.pick in: [heads, tails]\nflow.give $side.value'],
    },
  },
  {
    id: 'bedtime',
    title: 'Bedtime in one tap',
    ask: 'A Bedtime button: quiet, torch off, alarm at seven.',
    where: 'It asks before it changes anything, unless you choose Always.',
    hue: '#C2408E',
    files: {
      'routines/bedtime.cue': ['subroutine', 'title "Bedtime"\nvolume.set level: 15\ntorch.off\nalarm.set hour: 7 minute: 0 label: "Morning"'],
    },
  },
  {
    id: 'glance',
    title: 'A strip with the time and battery',
    ask: 'A strip across home with the time and the battery.',
    where: 'Then hold home, tap Add, then Add widget, and pick Glance.',
    hue: '#1F6CC4',
    files: {
      'widgets/glance.cue': [
        'cue',
        'title: "Glance"\nsize: [4, 1]\nlive: ["time", "battery"]\nview: {\n\troot: "r"\n\tcomponents: [\n\t\t{id: "r", component: "Row", align: "between", children: ["t", "b"]},\n\t\t{id: "t", component: "Text", style: "big", text: "{/time/hm}"},\n\t\t{id: "b", component: "Text", style: "big", text: "{/battery/percent}%"},\n\t]\n}',
      ],
    },
  },
  {
    id: 'battery-low',
    title: 'Tell me when the battery is low',
    ask: 'Tell me once when the battery drops under 20%.',
    where: 'It checks every 15 minutes by itself and tells you once.',
    hue: '#1E9F6F',
    files: {
      'routines/battery-low.cue': [
        'subroutine',
        'title "Battery low"\ntime.every 15m\nb = battery.get\nflow.if $b.level < 20 once {\n  phone.notify title: "Battery low" text: "${b.level}% left"\n}',
      ],
    },
  },
  {
    id: 'car-near',
    title: 'Tell me when the car is near',
    ask: "Let me know when I'm near the car, by its Bluetooth.",
    where: 'Change "Car" to your car\'s Bluetooth name. It tells you when the car turns up, and not again until it has gone and come back.',
    hue: '#1F8FC4',
    files: {
      'routines/car-near.cue': [
        'subroutine',
        'title "Car is near"\ntime.every 5m\naround = bluetooth.scan\ncar = list.where in: $around.devices field: "name" op: "=" value: "Car"\nflow.if $car.items notEmpty once {\n  notice.tell title: "The car is near"\n}',
      ],
    },
  },
  {
    id: 'pause',
    title: "Pause the music, if it's playing",
    ask: "A button that pauses whatever's playing, and does nothing if nothing is.",
    where: "Hold home, tap What Boldly can do, and it's under Yours.",
    hue: '#E0603A',
    files: {
      'routines/pause-if-playing.cue': ['subroutine', 'title "Pause if playing"\nmusic = media.now\nflow.if $music.playing == true {\n  media.toggle\n}'],
    },
  },
  {
    id: 'night',
    title: 'A calmer home by night',
    ask: 'Make home dark with slower lines and an orange accent.',
    where: 'This replaces your whole look file. Boldly lists what would change first, and Undo puts your old look back.',
    hue: '#E0562B',
    files: {
      'theme.cue': ['cue', 'background: "strands/calm"\nlook: "dark"\naccent: "#E0562B"\ndrift: "gentle"'],
    },
  },
  {
    id: 'dice',
    title: 'Roll a die',
    ask: 'A button that rolls a die.',
    where: "Hold home, tap What Boldly can do, and it's under Yours.",
    hue: '#E0A100',
    files: {
      'routines/dice.cue': ['subroutine', 'title "Roll a die"\nroll = rand.int from: 1 to: 6\nflow.give $roll.value'],
    },
  },
]

// Bigger things that already come with Boldly, made of files you can change.
export const builtIn = [
  {
    id: 'codes',
    title: 'Your loyalty cards, in the hold menu',
    ask: 'Put my loyalty cards in the hold menu, so I can show one at the till without opening an app.',
    media: 'codes.webp',
    alt: 'A recording: holding home and tapping Codes lists the saved cards; tapping one shows its code full screen',
    text: 'Hold home and tap Codes. Scan a card once, and after that it fills the screen, bright, for the scanner at the till. The camera and the code drawing come with Boldly; where the list sits and what a tap does are one file, menu.cue.',
    doc: 'cookbook/#your-loyalty-cards-in-the-hold-menu',
  },
  {
    id: 'videos',
    title: 'Your films and series',
    ask: 'Make me an app for the films and series on my Jellyfin, with carry on watching first.',
    media: 'videos.webp',
    alt: 'A recording: the Videos app with shelves of film posters from a Jellyfin server',
    text: 'Videos is a whole app made of files, for your own Jellyfin server: carry on watching, what is new, every film and series, and a player that picks up where you left off. The shelves and screens are CUE files your agent can rearrange.',
    doc: 'cookbook/#your-films-and-series',
  },
  {
    id: 'torch',
    title: "A torch that knows when it's dark",
    ask: "Turn the torch on when the room goes dark, and let me drag where dark starts.",
    media: 'app.webp',
    alt: 'A recording: Torch by light, a dial following the light sensor as the room gets dark and bright again',
    text: 'Torch by light is a full-screen app in under 100 lines: a dial on the light sensor with two marks you drag, and a routine that switches the torch once the room has been dark for two seconds. It is in All apps.',
    doc: 'cookbook/#the-torch-that-knows-when-its-dark',
  },
]

// One gallery item as the Markdown an agent would send: what Boldly reads
// when it's shared, copied or opened.
export function asAnswer(item) {
  const blocks = Object.entries(item.files).map(([path, [lang, text]]) => `<!-- boldly:file ${path} -->\n\`\`\`${lang}\n${text}\n\`\`\``)
  return `${item.title}, from the Boldly gallery.\n\n${blocks.join('\n\n')}\n`
}
