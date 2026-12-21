/**
 * Typical appliances and their power: [name, watts, hours a day]. Used to fill rows quickly on the site assessment
 * form and in the solar needs simulator; the watts and hours can always be changed.
 */
export const APPLIANCES: [string, number, number][] = [
  ['LED bulb', 10, 8], ['Ceiling / standing fan', 75, 10], ['TV', 100, 6], ['Fridge', 150, 24], ['Freezer', 200, 24],
  ['Laptop', 65, 6], ['Desktop computer', 200, 8], ['Wi-Fi router', 15, 24], ['CCTV / DVR', 30, 24], ['Water pump (1 hp)', 750, 1],
  ['Borehole pump', 1100, 1], ['Air conditioner 1 hp', 900, 6], ['Air conditioner 1.5 hp', 1300, 6], ['Microwave', 1000, 0.3],
  ['Washing machine', 500, 1], ['Pressing iron', 1000, 0.5], ['Electric kettle', 1500, 0.2], ['Sound system', 150, 3],
  // businesses
  ['Display chiller', 300, 24], ['Printer / photocopier', 400, 2], ['POS terminal', 15, 10], ['Hair clipper', 15, 8],
  ['Hair dryer', 1200, 2], ['Sewing machine', 100, 6], ['Blender', 400, 0.5], ['Security light (outdoor)', 50, 12],
]

/** Quick starting lists for the simulator: [label, [appliance, quantity][]]. */
export const LOAD_TEMPLATES: [string, [string, number][]][] = [
  ['1-bed flat', [['LED bulb', 6], ['Ceiling / standing fan', 2], ['TV', 1], ['Fridge', 1], ['Wi-Fi router', 1], ['Laptop', 1]]],
  ['3-bed home', [['LED bulb', 15], ['Ceiling / standing fan', 4], ['TV', 2], ['Fridge', 1], ['Freezer', 1], ['Wi-Fi router', 1], ['Laptop', 2],
    ['Air conditioner 1 hp', 1], ['Water pump (1 hp)', 1], ['Washing machine', 1], ['Pressing iron', 1]]],
  ['Small shop', [['LED bulb', 8], ['Ceiling / standing fan', 2], ['Display chiller', 1], ['POS terminal', 1], ['CCTV / DVR', 1], ['Security light (outdoor)', 2]]],
  ['Office', [['LED bulb', 12], ['Ceiling / standing fan', 4], ['Desktop computer', 4], ['Laptop', 3], ['Printer / photocopier', 1], ['Wi-Fi router', 1],
    ['Air conditioner 1.5 hp', 2], ['CCTV / DVR', 1]]],
]
