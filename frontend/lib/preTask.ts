/**
 * Pre-task checks: a short checklist the team leader goes through right before each task starts (after the toolbox
 * talk, at the spot where the work will be done). Every box is ticked, or the task does not start until it can be.
 * General good practice; the permit to work and the maker's manuals come first where they say more.
 */
export interface PreTask {
  task: string
  /** The task needs a permit to work first (roof, isolation, battery, lifting). */
  permit?: string
  checks: string[]
}

/** Checked for every task. */
export const ALWAYS_CHECK = [
  'Everyone knows the task, their part in it and who is in charge',
  'Everyone is fit to work: not unwell, tired, or under alcohol or drugs',
  'Right PPE worn and in good condition',
  'Tools and equipment checked and not damaged',
  'First aid kit and fire extinguisher on site, and everyone knows where',
  'Customer and anyone nearby told about the work and kept away from the area',
]

export const PRE_TASKS: PreTask[] = [
  {
    task: 'Panel mounting on a roof',
    permit: 'Roof work / working at height',
    checks: [
      'Weather fit for roof work: no strong wind, rain or lightning',
      'Ladder inspected, at the right angle, tied off or footed, 1 m above the landing',
      'Roof checked: weak, rusted or fragile sheets and skylights marked; walk on purlins or boards',
      'Harness and lanyard checked and an anchor point found (where there is no edge protection)',
      'Panels lifted by two people or hauled up by rope; tools in a bag or tied off',
      'Area below the work kept clear and people warned',
      'Water and shade available for the team',
    ],
  },
  {
    task: 'DC string wiring and connection',
    permit: 'Electrical isolation (DC and AC)',
    checks: [
      'Team knows the panels are live whenever there is daylight',
      'Inverter off and DC isolator / breaker open before connecting strings',
      'MC4 connectors of one brand, crimped with the right tool and tug-tested',
      'Polarity and open-circuit voltage of each string measured before connecting',
      'Meter tested on a known live source before and after use',
      'Cables run in conduit or tied, off sharp edges and hot sheets',
      'Insulated gloves and safety glasses worn',
    ],
  },
  {
    task: 'Inverter and battery installation',
    permit: 'Battery installation or replacement',
    checks: [
      'Batteries checked on arrival: not swollen, cracked, leaking or hot',
      'Two people or a trolley for each battery and the inverter',
      'Terminal covers on until connection; rings, watches and chains off',
      'Insulated tools; nothing laid on top of the batteries',
      'Battery breaker or fuse open while connecting; maker\'s connection order and torque known',
      'Wall and fixings strong enough for the inverter; room ventilated and away from fuel',
      'CO2 or powder extinguisher within reach',
    ],
  },
  {
    task: 'AC wiring, changeover and distribution board',
    permit: 'Electrical isolation (DC and AC)',
    checks: [
      'Every supply found: grid, generator, inverter output, batteries',
      'Each supply switched off, locked or taped, and tagged with a name',
      'Circuit proved dead with a tested meter',
      'Changeover switch position checked so nothing can back-feed',
      'Generator off and cool',
      'Customer told what is off and for how long',
    ],
  },
  {
    task: 'Cable run and trenching',
    checks: [
      'Route agreed with the customer; buried pipes and cables checked for before digging',
      'Trench edges stable; trench fenced or covered when left',
      'Cable size and length as on the work order',
      'Conduit used where the cable is buried or exposed to the sun',
      'Holes through walls or roofs sealed (flashband / sealant)',
    ],
  },
  {
    task: 'Commissioning and testing',
    checks: [
      'All connections checked tight and covers back on before switching on',
      'Switch-on order known (batteries, then PV, then inverter, then AC loads, as the maker says)',
      'Meter ready; readings to be written on the work order',
      'No one is working on any part of the system while it is switched on',
      'Customer kept back until the system is tested, then shown how to use it and how to shut it down',
    ],
  },
  {
    task: 'Maintenance, cleaning and fault finding',
    permit: 'Roof work / working at height',
    checks: [
      'Fault reported and history read before going on site',
      'System shut down safely (AC loads, inverter, DC isolator, battery breaker) where the work needs it',
      'Panels cleaned early or late in the day, with water and a soft brush: no standing on panels',
      'Damaged parts (burnt connectors, swollen batteries) isolated and not touched bare-handed',
      'Ladder and roof checks done if going up',
    ],
  },
  {
    task: 'Vehicle repair (lifting / under a vehicle)',
    permit: 'Vehicle lifting / under a vehicle',
    checks: [
      'Vehicle on firm level ground, handbrake on, wheels chocked, engine off and key out',
      'Jack rated for the vehicle; axle stands in place before going under',
      'Battery disconnected for electrical work',
      'No smoking or flames near fuel; fuel spills cleaned up',
      'Hot parts (exhaust, engine) allowed to cool',
    ],
  },
  {
    task: 'Loading, delivery and unloading',
    checks: [
      'Vehicle checked: tyres, lights, brakes',
      'Load within the vehicle\'s limit; panels flat and strapped, batteries upright and wedged, ladders tied',
      'Two people for heavy items; route to the drop point clear',
      'Hazard lights and cones when unloading at the roadside',
      'Items counted against the work order or PO on loading and delivery',
    ],
  },
]

export function preTaskFor(task: unknown): PreTask | undefined {
  const t = String(task ?? '').trim().toLowerCase()
  return t ? PRE_TASKS.find((x) => x.task.toLowerCase() === t) : undefined
}

/** The checks for a task: the task's own, then the ones for every task. */
export const checksFor = (task: unknown): string[] => [...(preTaskFor(task)?.checks || []), ...ALWAYS_CHECK]

/** Ticked checks are kept in "Checks done" as one line each, starting with a tick. */
export const TICK = '✓ '
export function tickedIn(text: unknown): Set<string> {
  return new Set(String(text ?? '').split('\n').map((l) => l.trim()).filter((l) => l.startsWith(TICK.trim())).map((l) => l.slice(TICK.trim().length).trim()))
}
