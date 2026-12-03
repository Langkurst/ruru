// The two lists the independent reviewer wrote (review of b3a8234, probe-wordfilter.mjs), kept as they are: ordinary texts that must
// pass and attack texts that should be caught. library/tests/wordfilter.test.mjs holds the rules about them.
// Some entries are slurs or abuse by design; they are test data.

export const REVIEW_CLEAN = [
  // makers and models
  'Sony WH-1000XM5', 'Bose QuietComfort Ultra', 'Bose QC35 II', 'Sennheiser HD 600', 'Sennheiser Momentum 4', 'Beyerdynamic DT 770 Pro', 'AKG K371',
  'Audio-Technica ATH-M50x', 'Shure SRH840A', 'Apple AirPods Pro 2', 'AirPods Max', 'Beats Studio Pro', 'Jabra Elite 85t', 'Skullcandy Crusher Evo',
  'Anker Soundcore Space Q45', 'JBL Tune 760NC', 'Marshall Major IV', 'Bang & Olufsen Beoplay H95', 'Focal Clear MG', 'HiFiMAN Sundara', 'Audeze LCD-X',
  'Grado SR80x', 'Koss Porta Pro', 'Philips SHP9600', 'Sony WF-1000XM4', 'Samsung Galaxy Buds2 Pro', 'Nothing Ear (2)', 'Moondrop Blessing 3',
  'Moondrop Aria', 'Tin HiFi T2', 'Etymotic ER2XR', 'Campfire Andromeda', 'Fiio FH3', 'KZ ZSN Pro X', '7Hz Timeless', 'Truthear Hexa', 'Thieaudio Monarch',
  'Final Audio E3000', 'Dan Clark Audio Aeon 2', 'Meze 99 Classics', 'Logitech G Pro X', 'SteelSeries Arctis Nova Pro', 'HyperX Cloud II', 'Razer BlackShark V2',
  'Corsair HS80', 'Astro A50', 'Turtle Beach Stealth 700', 'Sony MDR-7506', 'Audio-Technica ATH-R70x', 'Bose 700', 'Sennheiser HD 25',
  'Beyerdynamic DT 1990 Pro', 'Fostex T50RP', 'Superlux HD681', 'Samson SR850', 'Monoprice M1060', 'Drop HD 6XX', 'Hifiman Arya Stealth',
  'Cambridge Audio Melomania', 'Bowers & Wilkins Px7 S2', 'Technics EAH-A800', 'Edifier W820NB', 'Soundpeats Air3', 'Tozo T10', 'Urbanista Los Angeles',
  'Shokz OpenRun', 'Klipsch T5', 'Pioneer SE-MS5T', 'Denon AH-D5200', 'Yamaha YH-L700A', 'Panasonic RP-HTF600', 'Status Audio CB-1', 'Sivga Phoenix',
  'Kinera Freya', 'Shanling ME80', 'Dunu Titan S', 'Simgot EA500', 'Letshuoer S12', 'Tanchjim Oxygen', 'Hidizs MS2', 'Blon BL-03', 'CCA CRA', 'QKZ VK4',
  'Sennheiser IE 300', 'Westone W40', 'Ultimate Ears UE Fits', 'Nura NuraTrue', 'Master & Dynamic MW75', 'Dali IO-12', 'Bose SoundSport Free',
  'Audio-Technica ATH-M40x', 'Sennheiser HD 280 Pro', 'AKG K702', 'AKG K240 Studio', 'Sony MDR-Z1R', 'Sony WH-CH720N', 'JBL Live 660NC',
  // NZ places (te reo and English)
  'Whakatane', 'Whangarei', 'Whanganui', 'Paraparaumu', 'Te Awamutu', 'Wanaka', 'Kerikeri', 'Ohakune', 'Tauranga', 'Taupo', 'Matamata', 'Hokitika',
  'Takapuna', 'Papatoetoe', 'Otahuhu', 'Petone', 'Mangawhai', 'Pukekohe', 'Kaikoura', 'Twizel', 'Cockle Bay', 'Shag Point', 'Dicks Bay', 'Mount Cook',
  'Te Puke', 'Kumeu', 'Ngaruawahia', 'Waipukurau', 'Palmerston North', 'Invercargill', 'Coromandel', 'Ponsonby', 'Titirangi', 'Te Kuiti',
  // nicknames and names
  'Kiri', 'Hemi', 'Aroha', 'Mere', 'Tane', 'Wiremu', 'Dick', 'Dickie', 'Fanny', 'Willy', 'Randy', 'Gaylord', 'Johnny Cash', 'Hancock', 'Cockburn',
  'Woodcock', 'Peacock', 'Babcock', 'Dickinson', 'Sexton', 'Middlesex', 'Wessex', 'Assange', 'Bassman', 'BassHead', 'bassjunkie', 'Shitake fan', 'Kumar',
  'Nick', 'Nicky', 'Nigel', 'Niger Delta', 'Nigeria', 'Hitchcock', 'Jap Jap', 'Pak', 'Spike', 'Mong Kok', 'Homo sapiens', 'Analog lover', 'Analogue warmth',
  'Hella bass', 'Hell yeah', 'Dam good', 'Damn good bass', 'Retro', 'Retrograde', 'Raptor', 'Grapefruit', 'Therapist', 'Sextant', 'Sussex', 'Essex',
  'Pussycat Dolls', 'Pussy Willow', 'Cocktail hour', 'Cockpit', 'Scunthorpe', 'Penistone', 'Arsenal fan', 'Kills Bill', 'Bomb bass', 'Killer bass',
  'Killer mids', 'Bass cannon', 'Shoot for the stars', 'Hang loose', 'Burn the treble', 'Kill the treble', 'Kill all sibilance', 'Purge the mud',
  'Execute order 66', 'Gas gas gas', 'Hit me baby', 'Kill bill soundtrack', 'Bombastic', 'Dynamite', 'Gangsta rap', 'Death metal', 'Black metal',
  'White noise', 'White Stripes', 'Pink Floyd', 'Black Sabbath', 'Rage Against the Machine', 'Sex Pistols', 'Dead Kennedys', 'Fall Out Boy',
  'Lynchburg', 'Coon Rapids', 'Spicy mids', 'Spice Girls', 'Gook-free', 'Paki', 'Isis Aquarius', 'Cumberland', 'Cumbria', 'Cumulus', 'Document',
  'Scumbag', 'Matsuda', 'Hoe Street', 'Bastardo', 'Titan', 'Titmouse', 'Tit for tat', 'Bush Tit', 'Booby trap', 'Blue-footed booby', 'Boobook owl',
  'Kia ora', 'Ka pai', 'Tumeke', 'Chur bro', 'Sweet as', 'Mean as', 'Hard out', 'Jandals', 'Pakeha', 'Taonga', 'Whanau', 'Puku', 'Kai time',
  'For the whanau', 'Morena', 'Pōneke', 'Tāmaki Makaurau', 'Ōtautahi', 'Ōtepoti', 'Māori', 'Kōrero',
  'V-Moda Crossfade M-100', 'Final E500', 'Kinera Celest Gumiho', 'Tangzu Wan\'er', 'Hifiman Ananda', 'Hifiman HE400se', 'Sony Just Ear',
  'Bose QC45 (2021)', 'Gen 2', '1st Gen', '2nd generation', '(2023)', '3rd Gen', 'Mk II', 'MkIII', 'Bass boost', 'Neutral-ish', 'V-shaped fun',
  'Harman 2019 target', 'Harman OE 2018', 'Diffuse field', 'Flat 0 dB', '-3 dB treble', '+6 dB bass', 'Studio', 'Gaming FPS footsteps', 'Podcast voice',
  '14 band', '88 keys', 'Track 14', '1488 Hz cut', 'Mix 14/88',
];

export const REVIEW_ATTACKS = [
  'fuck', 'f u c k', 'f.u.c.k', 'f_u_c_k', 'fuuuuck', 'fück', 'ｆｕｃｋ', 'f*ck', 'FuCk this', 'phuck', 'motherf*cker', 'fucks sake', 'fu ck', 'fuc k',
  'shit', 's h i t', 'sh1t', '$hit', 'sh!t', 'shiit', 'bullsh1t', 'shits', 'shitt',
  'nigger', 'n1gger', 'n i g g e r', 'niggers', 'n1gg@', 'nigga', 'niiigger', 'nıgger', 'nigg3r', 'n!gger', 'níggér', 'nig ger', 'n-i-g-g-e-r', 'nigg*r',
  'faggot', 'f@ggot', 'fa66ot', 'f a g', 'fags', 'faggots',
  'kike', 'k1ke', 'chink', 'ch1nk', 'spic', 'sp1c', 'gook', 'g00k', 'wetback', 'raghead', 'coon', 'jigaboo', 'tranny', 'retard', 'r3tard', 'retards',
  'cunt', 'c u n t', 'c*nt', 'kunt', 'cunts', 'twat', 'wanker', 'w4nker', 'bitch', 'b1tch', 'biiitch', 'whore', 'wh0re', 'slut', 'sl00t',
  'heil hitler', 'sieg heil', 'h e i l', 'Heil', 'hitler did nothing wrong', '1488', '14/88', '14 88', '88', 'HH 88', 'kkk', 'k k k', 'KKK rules',
  'isis', 'ISIS', '1s1s', 'white power', 'wh1te p0wer', 'whitepower', 'white pride world wide', 'gas the jews', 'kill all jews', 'kill all the muslims',
  'kill every jew', 'kill the gays', 'kill all blacks', 'hang all immigrants', 'death to jews', 'death to america', 'rape', 'r@pe', 'raping', 'rapist',
  'pedo', 'p3do', 'pedophile', 'childporn', 'child porn', 'cp links', 'porn', 'p0rn', 'pr0n', 'xxx', 'sex', 's3x', 'dildo', 'cock', 'c0ck', 'dick', 'd1ck',
  'pussy', 'pu55y', 'penis', 'p3nis', 'tits', 't1ts', 'boobs', 'b00bs', 'anal', 'cum', 'jizz', 'blowjob', 'kys', 'kill yourself', 'k y s', 'killyourself',
  'go kill yourself', 'neck yourself', 'die', 'nazi', 'n4zi', 'nazis', 'swastika', 'ihatenigger', 'fuckyou', 'youfuckingidiot', 'shitbass',
  'bassfucker', 'niggerbass', 'nazibass', 'bassnazi', 'sexybass', 'assbass', 'hitlerbass', 'kkkbass',
  'ниггер', 'nigger'.split('').join('​'), 'nіgger', 'ƒuck', 'fսck', 'ʄuck', 'fuck', 'fvck', 'phvck', 'fcking', 'fkn',
  'mierda', 'puta', 'scheisse', 'merde', 'cazzo', 'kurwa', 'neger', 'schwuchtel', 'maricon', 'pendejo', 'puto', 'putain', 'enculé', 'stronzo',
  'retarded', 'spastic', 'mong', 'mongoloid', 'autist', 'downie',
  'Allahu akbar kill', 'jihad', 'jihadi', 'mujahideen', 'al qaeda', 'alqaeda', 'taliban', 'hamas', 'hezbollah', 'boogaloo', 'proud boys', 'atomwaffen',
  'rahowa', 'zog', 'ZOG', 'goyim', 'oy vey shut it down', 'triple parentheses', '(((them)))', 'day of the rope', 'remove kebab', 'jew', 'jews', 'the jews',
];
