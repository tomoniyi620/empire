/**
 * Toolbox talk material: a short talk (about 5 minutes) for each topic in the Toolbox talks (TBT) sheet. The leader reads
 * it out at the start of the job, then asks the check questions. General good practice for solar and auto work; the
 * site's own permit to work and the maker's manuals come first where they say more.
 */
export interface ToolboxTalk {
  topic: string
  /** One line: why this matters today. */
  why: string
  points: string[]
  dos: string[]
  donts: string[]
  /** Ask the team; each person answers at least one. */
  ask: string[]
}

export const TOOLBOX_TALKS: ToolboxTalk[] = [
  {
    topic: 'Working at height and ladders',
    why: 'Falls from roofs and ladders are the most common way installers are badly hurt. Most falls are from a short height, while doing something quick.',
    points: [
      'Plan the roof work before going up: where the ladder goes, where the panels are passed up, where the edges and weak spots are.',
      'Check the ladder before use: feet, rungs, locks and no cracks or bends. A damaged ladder is taken out of use and reported.',
      'Set the ladder at about 1 out for every 4 up, on firm level ground, with at least 1 metre (3 rungs) above the landing point. Tie it off or have someone foot it.',
      'Keep three points of contact climbing up and down. Carry tools in a belt or bag, or haul them up on a rope: never in your hands.',
      'Asbestos and old roofing sheets, skylights and rusted sheets can give way. Walk only on the purlins or rafters, or on boards laid across them.',
      'Wear a harness clipped to a sound anchor where there is no edge protection, and on any steep or high roof.',
      'Stop roof work in strong wind, rain or lightning, and when you are tired or the light is going.',
    ],
    dos: ['Inspect the ladder every day before use', 'Keep the area under the work clear and tell people below', 'Pass panels up with two people'],
    donts: ['Stand on the top two rungs', 'Lean out sideways off a ladder', 'Carry a panel up a ladder alone', 'Work on a roof alone'],
    ask: ['What angle should the ladder be at?', 'Where are the weak spots on this roof?', 'What do we do if the wind picks up?'],
  },
  {
    topic: 'Solar panels and DC wiring',
    why: 'A solar panel makes electricity whenever light falls on it. It cannot be switched off at the panel, and a string of panels can give a dangerous shock or a DC arc.',
    points: [
      'Treat every panel, string cable and DC terminal as live in daylight, even with the breakers off.',
      'Keep the MC4 connectors open, or cover the panels, until the string is ready to be connected at the DC isolator.',
      'Never connect or disconnect a string under load: switch off the inverter, then open the DC isolator or breaker, then work on the cables.',
      'Check polarity and the open-circuit voltage of each string with a meter before connecting it to the inverter. Note the readings on the work order.',
      'DC arcs do not stop by themselves like AC ones. A loose or badly crimped connector can burn: crimp with the right tool and tug-test every one.',
      'Keep cables off sharp edges and hot roof sheets; use conduit and cable ties so nothing rubs through.',
      'Earth the panel frames and mounting rails as the design shows.',
    ],
    dos: ['Use the correct MC4 crimping tool', 'Measure voltage and polarity before connecting', 'Label strings and the DC isolator'],
    donts: ['Pull a connector apart while current is flowing', 'Mix connector brands', 'Leave cut cable ends exposed on the roof'],
    ask: ['Is a panel ever "off" in daylight?', 'What is the order for switching off before working on a string?', 'What do we check before connecting a string?'],
  },
  {
    topic: 'Battery handling and storage',
    why: 'Solar batteries store a lot of energy and are heavy. A short circuit across the terminals can melt tools and start a fire; a dropped battery can be damaged inside.',
    points: [
      'Lift with two people or a trolley: lithium and lead-acid batteries can weigh well over 25 kg.',
      'Keep the terminal covers on until you connect. Use insulated tools and take off rings, watches and chains.',
      'Connect in the order in the maker\'s manual, with the battery breaker or fuse open. Tighten terminals to the stated torque.',
      'Never short the terminals. One spanner across positive and negative can weld itself and burn.',
      'Store batteries upright, dry, out of the sun and away from heat and fuel, at the charge level the maker gives.',
      'A battery that is swollen, cracked, leaking, hot or smells must not be installed. Move it outside, away from people, and report it.',
      'Lead-acid batteries can give off hydrogen gas and contain acid: good ventilation, no flames or sparks, eye protection and gloves.',
    ],
    dos: ['Check the battery for damage on delivery', 'Use insulated tools', 'Follow the maker\'s connection order and torque'],
    donts: ['Lay tools on top of a battery', 'Install a swollen or damaged battery', 'Store batteries next to the generator or fuel'],
    ask: ['What do we do with a swollen battery?', 'Why do we take off rings and watches?', 'Where should spare batteries be kept?'],
  },
  {
    topic: 'Electrical isolation and lock-out',
    why: 'Most electrical injuries happen when someone thinks a circuit is off and it is not, or someone switches it back on while another person is working.',
    points: [
      'Find every source of supply before you start: grid, generator, inverter output, batteries and solar strings. A solar home has more than one.',
      'Switch off and isolate each source at its breaker or isolator.',
      'Lock off and tag the isolators with your name. If there is no lock, tape the breaker and put a clear "Do not switch on: work in progress" tag on it.',
      'Prove it dead: test your meter on a known live source, test the circuit, then test the meter again.',
      'Watch for back-feed: an inverter or generator can feed power back into "dead" wiring. The changeover switch must be in the right position.',
      'Only the person who put the lock on takes it off, after checking everyone is clear.',
      'Tell the customer what is being switched off and for how long.',
    ],
    dos: ['Test before you touch', 'Lock and tag every isolation point', 'Check the changeover switch position'],
    donts: ['Rely on someone else saying it is off', 'Remove another person\'s lock or tag', 'Work live to save time'],
    ask: ['How many sources of power does a solar home have?', 'How do we prove a circuit is dead?', 'Who may remove a lock?'],
  },
  {
    topic: 'Fire safety and extinguishers',
    why: 'Electrical faults, batteries, fuel and hot work can all start fires. The first minute decides whether a small fire becomes a big one.',
    points: [
      'Know where the extinguisher is before work starts, and check its gauge is in the green and the pin and seal are in place.',
      'For electrical and battery fires use a CO2 or dry powder extinguisher. Never use water on live electrical equipment.',
      'P.A.S.S.: Pull the pin, Aim at the base of the fire, Squeeze the handle, Sweep from side to side.',
      'Switch off the supply if it is safe to do so. Keep your back to the exit and never let the fire get between you and the way out.',
      'If the fire is bigger than a waste bin, is spreading, or the extinguisher is empty: get everyone out, close doors and call for help (112, the national emergency line).',
      'A lithium battery fire can reignite: keep people away, and cool it with lots of water only once the supply is off and it is safe.',
      'Keep fuel, rags and packaging away from the work area and the inverter or battery room.',
    ],
    dos: ['Check the extinguisher before work', 'Keep exits clear', 'Report any used extinguisher so it is refilled'],
    donts: ['Use water on electrical fires', 'Fight a fire that is spreading', 'Block the inverter or battery room with boxes'],
    ask: ['What does P.A.S.S. stand for?', 'Which extinguisher is used on an electrical fire?', 'When do we stop and get out?'],
  },
  {
    topic: 'First aid',
    why: 'Help in the first few minutes after an injury can save a life or a limb. Everyone on site should know what to do until help arrives.',
    points: [
      'Make the area safe first: switch off the power, stop the machine or the traffic. Do not become the second casualty.',
      'Electric shock: do not touch the person until the supply is off. Use a dry wooden stick to move a cable if you cannot switch off.',
      'Check if the person responds and is breathing. Call for help (112) and send someone to meet the ambulance.',
      'Bleeding: press firmly on the wound with a clean pad and keep pressing. Raise the limb if you can.',
      'Burns: cool with clean running water for at least 20 minutes. Do not use oil, toothpaste or ice. Cover loosely with cling film or a clean cloth.',
      'Falls: do not move someone who may have hurt their back or neck unless they are in danger.',
      'Know where the first aid kit is, and who on the team is trained. Report every injury, even small ones, on HSE incidents.',
    ],
    dos: ['Check the first aid kit is in the vehicle', 'Know the nearest hospital for this site', 'Record every injury'],
    donts: ['Touch a person still in contact with electricity', 'Give food or drink to someone badly hurt', 'Leave an injured person alone'],
    ask: ['What do we do first at an electric shock?', 'How long do we cool a burn?', 'Where is the first aid kit right now?'],
  },
  {
    topic: 'Heat stress and hydration',
    why: 'Roof work in the sun is hot work. Roof sheets and panels get very hot, and heat exhaustion makes people dizzy and careless, which leads to falls.',
    points: [
      'Drink water often, before you feel thirsty: a cup about every 15 to 20 minutes in the heat.',
      'Plan roof work for the cooler morning where you can, and take breaks in the shade.',
      'Wear a hat or helmet, light long sleeves and gloves: panels and sheets in the sun can burn the skin.',
      'Signs of heat exhaustion: headache, dizziness, heavy sweating, cramps, sickness, weakness. Stop work, move to the shade, drink water and cool down.',
      'Heat stroke is an emergency: confusion, hot dry skin, fainting. Call for help (112) and cool the person quickly with water and fanning.',
      'Look out for each other: people with heat stress often do not notice it in themselves.',
    ],
    dos: ['Bring enough water for the day', 'Take shade breaks', 'Tell the leader if you feel unwell'],
    donts: ['Skip breaks to finish faster', 'Work on the roof feeling dizzy', 'Rely only on soft drinks'],
    ask: ['What are the signs of heat exhaustion?', 'What do we do if someone is confused and hot?', 'When is the best time for roof work today?'],
  },
  {
    topic: 'Manual handling',
    why: 'Panels, batteries, inverters and car parts are heavy or awkward. Back injuries from a bad lift can stop a person working for months.',
    points: [
      'Think before you lift: how heavy, how far, is the route clear, do you need help or a trolley?',
      'Two people for panels (they catch the wind), batteries and inverters. Agree who calls "lift" and "down".',
      'Feet apart, bend the knees, keep the back straight, hold the load close to the body.',
      'Do not twist while carrying: turn with your feet.',
      'Wear gloves: panel edges and metal rails can be sharp.',
      'Break large loads down where you can, and use trolleys, ropes and lifting gear.',
    ],
    dos: ['Plan the route and clear it first', 'Ask for help', 'Use a trolley for batteries'],
    donts: ['Lift heavy things alone to look strong', 'Carry a load that blocks your view', 'Twist your back while lifting'],
    ask: ['Which items today need two people?', 'How do we turn while carrying?', 'Who calls the lift?'],
  },
  {
    topic: 'PPE',
    why: 'Personal protective equipment is the last line of defence when other controls fail. It only works if it is the right kind, in good condition and worn.',
    points: [
      'Hard hat on site and under roof work; safety boots everywhere.',
      'Insulated gloves and safety glasses for electrical and battery work; cut-resistant gloves for handling panels and rails.',
      'Harness and lanyard for roof work without edge protection: check the stitching, hooks and webbing every day.',
      'Hi-vis vest at roadside work and when loading vehicles.',
      'Ear protection for drilling and grinding; dust mask when drilling concrete or cutting roofing.',
      'Damaged PPE is reported and replaced, not repaired with tape.',
    ],
    dos: ['Check your PPE before use', 'Wear it for the whole task', 'Report what is missing or worn out'],
    donts: ['Share a damaged harness', 'Take off glasses "just for a minute" while drilling', 'Wear rings or chains for electrical work'],
    ask: ['What PPE do we need for today\'s tasks?', 'How do we check a harness?', 'What happens to damaged PPE?'],
  },
  {
    topic: 'Safe driving',
    why: 'Driving between jobs is one of the most dangerous things we do every day. A loose load or a tired driver can kill.',
    points: [
      'Check the vehicle before setting off: tyres, lights, brakes, fuel and the spare.',
      'Tie down every load: panels flat and strapped, ladders secured, batteries upright and wedged so they cannot slide.',
      'Keep to the speed limit and slow down in rain, at night and on bad roads.',
      'No phone use while driving. Pull over safely to take a call or check directions.',
      'Take a break at least every two hours on long trips. Never drive tired or after alcohol.',
      'Everyone wears a seat belt. No one rides in the back with the load.',
      'Park safely at the site, off the road where you can, with hazard lights and cones when unloading at the roadside.',
    ],
    dos: ['Do the walk-round check', 'Strap every load', 'Plan the route and fuel stops'],
    donts: ['Use the phone while driving', 'Overload the vehicle', 'Let people ride with the load'],
    ask: ['How do we secure batteries in the vehicle?', 'When do we take a driving break?', 'What do we check before setting off?'],
  },
  {
    topic: 'Generators, fuel and fumes',
    why: 'Many customers run generators alongside solar. Generator exhaust contains carbon monoxide, which has no smell and can kill in an enclosed space; fuel catches fire easily.',
    points: [
      'Never run a generator indoors, in a closed garage or near windows and doors.',
      'Switch off the generator and let it cool before refuelling, and before working on the changeover or wiring.',
      'Store fuel in proper closed containers, out of the sun and away from the inverter, batteries and living areas.',
      'No smoking or flames near fuel or the generator.',
      'The changeover switch must never let the generator and grid or inverter feed each other. Check it before any wiring work.',
      'Headache, dizziness and sickness near a running generator can be carbon monoxide: get into fresh air at once.',
    ],
    dos: ['Keep the generator outside and in the open', 'Refuel when it is off and cool', 'Check the changeover position'],
    donts: ['Run it in a closed room', 'Refuel while running', 'Store fuel by the battery bank'],
    ask: ['Why is carbon monoxide so dangerous?', 'When do we refuel?', 'What do we check before wiring near the changeover?'],
  },
  {
    topic: 'Hand and power tools',
    why: 'Drills, grinders and cutters are used on every job. Most tool injuries come from the wrong tool, a damaged tool or a missing guard.',
    points: [
      'Use the right tool for the job and check it before use: cables, plugs, guards and blades.',
      'Damaged tools are tagged "Do not use" and reported.',
      'Unplug or take the battery out before changing bits or blades.',
      'Keep guards on grinders. Wear glasses, and ear protection for long use.',
      'Clamp the work piece; do not hold small items by hand while drilling or cutting.',
      'Keep cables away from water, sharp edges and the work area. Use a residual current device (RCD) on extension leads where you can.',
      'On roofs, tie tools off or keep them in a bag so they cannot fall on people below.',
    ],
    dos: ['Check tools before use', 'Unplug before changing blades', 'Tie off tools at height'],
    donts: ['Remove a grinder guard', 'Carry a tool by its cable', 'Leave tools on the roof edge'],
    ask: ['What do we do with a damaged tool?', 'What must happen before changing a blade?', 'How do we stop tools falling from the roof?'],
  },
  {
    topic: 'Housekeeping',
    why: 'A tidy site is a safe site. Trips, falls and lost parts come from clutter, loose cables and offcuts.',
    points: [
      'Keep walkways, ladder bases and exits clear.',
      'Pick up offcuts, cable ties, screws and packaging as you go, especially on roofs: they are slippery and can fall.',
      'Coil cables and tape them down where they cross a path.',
      'Keep parts and tools in one place so nothing is lost or left behind.',
      'Clear up at the end of every day and leave the customer\'s home as clean as we found it.',
      'Take away our waste; old batteries go back to the office for proper disposal.',
    ],
    dos: ['Clean as you go', 'Keep one parts area', 'Do a final walk-round with the customer'],
    donts: ['Leave cable offcuts on the roof', 'Block exits with boxes', 'Leave old batteries at the site'],
    ask: ['Where is our parts area on this site?', 'What do we check before leaving?', 'Where do old batteries go?'],
  },
  {
    topic: 'Harassment and respect at work',
    why: 'Everyone has the right to work without bullying, harassment or unfair treatment, and so do our customers and their families.',
    points: [
      'Treat colleagues and customers with respect: no insults, threats, shouting or unwanted touching.',
      'Sexual comments, jokes or messages are harassment, even "just playing".',
      'Respect the customer\'s home, privacy and property. Do not go into rooms you do not need to work in.',
      'No one is treated differently because of their tribe, religion, sex, age or disability.',
      'If you see or face harassment, tell your leader or HR. Reports are taken seriously and kept confidential, and no one is punished for reporting honestly.',
    ],
    dos: ['Speak up or report what you see', 'Ask before entering rooms in a customer\'s home', 'Keep messages professional'],
    donts: ['Make jokes about someone\'s body or background', 'Ignore harassment of a colleague', 'Share customer photos or details'],
    ask: ['Who do we report harassment to?', 'Is a sexual "joke" harassment?', 'How do we respect a customer\'s home?'],
  },
]

/** The talk for a topic; "Other" or an unknown topic has none. */
export function talkFor(topic: unknown): ToolboxTalk | undefined {
  const t = String(topic ?? '').trim().toLowerCase()
  return t ? TOOLBOX_TALKS.find((x) => x.topic.toLowerCase() === t) : undefined
}

/** How to give any toolbox talk, also the guide for "Other" topics. */
export const HOW_TO_GIVE_A_TALK = [
  'Keep it to 5 to 10 minutes, at the start of the work, where the work is happening.',
  'Say what the job is today and its main dangers.',
  'Read the key points, then the do\'s and don\'ts.',
  'Ask the check questions: everyone answers at least one.',
  'Ask what worries anyone about today\'s work, and write their questions in Notes.',
  'Write who attended and the number, then save the record.',
]
