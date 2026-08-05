/*
  Smart Fish Tank sensor enclosure — dimensional structure-check model
  Units: millimetres

  Coordinate system in the assembled view:
    X = enclosure width
    Y = enclosure depth / distance away from the mounting wall
    Z = enclosure height

  This file separates printable parts from coloured reference geometry.
  Change `selected_part` in OpenSCAD Customizer or at the top of this file.

  Before a final print, measure and update:
    - breadboard_length / breadboard_height / breadboard_depth
    - actual ADS1115, INA3221 and TCS34725 PCB dimensions
    - BNC connector axis and plug service clearance
    - USB cable plug dimensions
    - aquarium_glass_thickness

  The Ammonia Alert card outline is only a visual placeholder because the
  manufacturer does not publish a mechanical drawing. The optical head aligns
  to the sensing disc, not to the card's outer edge.
*/

// ---------- Customizer ----------

selected_part = "assembly";
// [assembly, one_piece_preview, one_piece_body, exploded, section, electronics_layout, optical_assembly, optical_section, body, lid, mounting_plate, optical_head, tcs_carrier, bnc_plate, wet_sensor_references]

show_reference_parts = true;
show_reference_labels = true;
show_wet_sensor_references = false;

// A full-size "800/830 point" breadboard varies by manufacturer.
breadboard_length = 170;     // [165:0.1:170]
breadboard_height = 55;      // [54.5:0.1:57]
breadboard_depth = 10;       // [8.5:0.1:10]

// Sensor face distance from the outside glass surface, excluding glass.
optical_sensor_gap = 3;      // [0.5:0.5:12]
aquarium_glass_thickness = 6; // [3:0.5:15]
tcs_wedge_angle = 5;         // [0, 5]

// Preview quality is intentionally lower than final-render quality.
$fn = $preview ? 32 : 64;
eps = 0.05;

// ---------- Verified / design dimensions ----------

case_w = 210;
case_d = 85;
case_h = 160;
wall = 3;
back_t = 3;
case_corner_r = 6;

plate_w = 198;
plate_h = 148;
plate_t = 3;
plate_x = 6;
plate_y = 8;
plate_z = 6;

lid_t = 3;
lid_lip_depth = 2.5;
lid_lip_wall = 1.5;
lid_fit_clearance = 0.4;
insert_pilot_d = 4.2;
lid_screw_clearance_d = 3.4;

gasket_nominal_t = 2;
gasket_groove_w = 2.4;
gasket_groove_depth = 1.55;

breadboard_pocket_w = 172;
breadboard_pocket_h = 60;
breadboard_local_x = (plate_w - breadboard_length) / 2;
breadboard_local_z = 82.5;

pico_w = 51;
pico_h = 21;
pico_pcb_t = 1;
pico_antenna_keepout_w = 14;
pico_antenna_keepout_h = 9;

ph_board_w = 42;
ph_board_h = 32;
ph_board_stack = 8;
ph_board_local_x = 16;
ph_board_local_z = 25;

ads_envelope_w = 36;
ads_envelope_h = 36;
ads_envelope_d = 15;
ads_local_x = 87;
ads_local_z = 23;

ina_envelope_w = 42;
ina_envelope_h = 36;
ina_envelope_d = 15;
ina_local_x = 137;
ina_local_z = 23;

optical_w = 46;
optical_d = 35;
optical_h = 40;
optical_wall = 3;
optical_window_w = 32;
optical_window_h = 28;
optical_travel = 12;
optical_cable_clearance = 12;

tcs_carrier_w = 32;
tcs_carrier_h = 28;
tcs_carrier_t = 2;
tcs_reference_w = 27;
tcs_reference_h = 23;
tcs_reference_stack = 3;
tcs_sensor_offset_x = 0;
tcs_sensor_offset_z = 0;

cable_port_d = 12.5;
cable_port_x = [45, 69, 93, 117, 141, 165];
cable_port_y = 42;

// Approximate BNC axis on the removable 38 x 40 mm plate.
// Update after checking the assembled socket and cable plug.
bnc_plate_hole_y = 12;
bnc_plate_hole_z = 25;

post_xz = [
  [10, 10],
  [case_w - 10, 10],
  [10, case_h - 10],
  [case_w - 10, case_h - 10]
];

// ---------- Design checks ----------

inner_w = case_w - 2 * wall;
inner_d = case_d - back_t;
inner_h = case_h - 2 * wall;

assert(plate_w <= inner_w - 2 * lid_fit_clearance,
       "Mounting plate is too wide for the enclosure.");
assert(plate_h <= inner_h - 2 * lid_fit_clearance,
       "Mounting plate is too tall for the enclosure.");
assert(breadboard_length <= breadboard_pocket_w,
       "Breadboard is longer than the adjustable pocket.");
assert(breadboard_height <= breadboard_pocket_h,
       "Breadboard is taller than the adjustable pocket.");
assert(breadboard_local_x >= 0 &&
       breadboard_local_x + breadboard_length <= plate_w,
       "Breadboard holder exceeds the mounting plate.");
assert(optical_sensor_gap >= 0.5 && optical_sensor_gap <= optical_travel,
       "Optical gap must remain inside the 0.5–12 mm travel range.");
assert(optical_travel + tcs_reference_stack + optical_cable_clearance <= optical_d,
       "Optical head is too shallow for travel, PCB and cable clearance.");
assert(case_corner_r > wall,
       "Outer corner radius must exceed the wall thickness.");

echo(str("Enclosure exterior: ", case_w, " x ", case_h, " x ", case_d, " mm"));
echo(str("Enclosure clear interior: ", inner_w, " x ", inner_h, " x ", inner_d, " mm"));
echo(str("Breadboard reference: ", breadboard_length, " x ", breadboard_height,
         " x ", breadboard_depth, " mm"));
echo(str("Effective optical distance before card offset: ",
         optical_sensor_gap + aquarium_glass_thickness, " mm"));

// ---------- Geometry helpers ----------

module cylinder_y(h, d) {
  rotate([-90, 0, 0]) cylinder(h = h, d = d);
}

module cylinder_x(h, d) {
  rotate([0, 90, 0]) cylinder(h = h, d = d);
}

// Rounded rectangular prism whose rounded face lies in the X-Z plane.
module rounded_xz_prism(size, r) {
  assert(size[0] > 2 * r && size[2] > 2 * r,
         "Rounded prism radius is too large.");
  hull() {
    for (x = [r, size[0] - r]) {
      for (z = [r, size[2] - r]) {
        translate([x, 0, z]) cylinder_y(size[1], 2 * r);
      }
    }
  }
}

module rounded_xz_ring(size, r, ring_w) {
  difference() {
    rounded_xz_prism(size, r);
    translate([ring_w, -eps, ring_w])
      rounded_xz_prism(
        [size[0] - 2 * ring_w, size[1] + 2 * eps,
         size[2] - 2 * ring_w],
        max(r - ring_w, 0.5)
      );
  }
}

module xz_frame(outer_size, inner_size, depth, outer_r = 3, inner_r = 2) {
  difference() {
    rounded_xz_prism([outer_size[0], depth, outer_size[1]], outer_r);
    translate([
      (outer_size[0] - inner_size[0]) / 2,
      -eps,
      (outer_size[1] - inner_size[1]) / 2
    ])
      rounded_xz_prism(
        [inner_size[0], depth + 2 * eps, inner_size[1]],
        inner_r
      );
  }
}

module slot_through_y(length, diameter, depth) {
  assert(length >= diameter, "Slot length must be at least its diameter.");
  hull() {
    for (x = [-(length - diameter) / 2, (length - diameter) / 2]) {
      translate([x, 0, 0]) cylinder_y(depth, diameter);
    }
  }
}

module reference_label(label_text, position, size = 5) {
  if (show_reference_labels) {
    color([0.08, 0.08, 0.08, 1])
      translate(position)
        rotate([90, 0, 0])
          linear_extrude(height = 0.45)
            mirror([1, 0, 0])
              text(label_text, size = size, halign = "center", valign = "center");
  }
}

// ---------- Enclosure body ----------

module lid_post_solid(x, z) {
  // Rear shoulder supports the removable mounting plate.
  translate([x, back_t - eps, z]) cylinder_y(plate_y - back_t + 2 * eps, 12);
  translate([x, back_t - eps, z]) cylinder_y(case_d - wall - back_t + eps, 8);
}

module enclosure_body() {
  difference() {
    union() {
      difference() {
        rounded_xz_prism([case_w, case_d, case_h], case_corner_r);

        // Open-front internal cavity.
        translate([wall, back_t, wall])
          rounded_xz_prism(
            [case_w - 2 * wall,
             case_d - back_t + eps,
             case_h - 2 * wall],
            case_corner_r - wall
          );
      }

      for (p = post_xz) lid_post_solid(p[0], p[1]);
    }

    // Six downward-facing cable gland / grommet knockouts.
    for (x = cable_port_x) {
      translate([x, cable_port_y, -eps])
        cylinder(h = wall + 2 * eps, d = cable_port_d);
    }

    // Replaceable BNC plate opening in the left wall.
    translate([-eps, 7, 24]) cube([wall + 2 * eps, 34, 36]);

    // Pico USB service opening in the right wall.
    translate([case_w - wall - eps, 16, 107])
      cube([wall + 2 * eps, 24, 18]);

    // Heat-set insert pilot holes, drilled from the front rim.
    for (p = post_xz) {
      translate([p[0], case_d - 13, p[1]])
        cylinder_y(13 + eps, insert_pilot_d);
    }
  }
}

// The BNC plate is created separately because its final hole position depends
// on the connector actually fitted to the SEN0161-V2 board.
module printable_bnc_plate() {
  difference() {
    translate([0, 0, 0]) cube([2.4, 38, 40]);
    translate([-eps, bnc_plate_hole_y, bnc_plate_hole_z])
      cylinder_x(2.4 + 2 * eps, 15);
    for (yz = [[6, 6], [32, 6], [6, 34], [32, 34]]) {
      translate([-eps, yz[0], yz[1]]) cylinder_x(2.4 + 2 * eps, 3.2);
    }
  }
}

// ---------- Lid and gasket ----------

module lid_gasket_preview() {
  gasket_outer_w = case_w - 11;
  gasket_outer_h = case_h - 11;
  translate([5.5, -gasket_nominal_t, 5.5])
    color([0.12, 0.12, 0.12, 0.65])
      rounded_xz_ring(
        [gasket_outer_w, gasket_nominal_t, gasket_outer_h],
        4.5,
        gasket_groove_w
      );
}

module enclosure_lid() {
  lip_inset = wall + lid_fit_clearance;
  lip_w = case_w - 2 * lip_inset;
  lip_h = case_h - 2 * lip_inset;
  gasket_outer_w = case_w - 11;
  gasket_outer_h = case_h - 11;

  difference() {
    union() {
      rounded_xz_prism([case_w, lid_t, case_h], case_corner_r);

      translate([lip_inset, -lid_lip_depth, lip_inset])
        rounded_xz_ring(
          [lip_w, lid_lip_depth + eps, lip_h],
          case_corner_r - lip_inset,
          lid_lip_wall
        );
    }

    // M3 screw clearance holes.
    for (p = post_xz) {
      translate([p[0], -lid_lip_depth - eps, p[1]])
        cylinder_y(lid_t + lid_lip_depth + 2 * eps,
                   lid_screw_clearance_d);
    }

    // 2 mm TPU gasket groove; nominal compression is about 22.5%.
    translate([5.5, -eps, 5.5])
      rounded_xz_ring(
        [gasket_outer_w, gasket_groove_depth + eps, gasket_outer_h],
        4.5,
        gasket_groove_w
      );
  }
}

// ---------- Removable electronics mounting plate ----------

module tray_outline(position, size, rise = 3, rail = 1.6) {
  translate([position[0], plate_t - eps, position[1]]) {
    cube([size[0], rise + eps, rail]);
    translate([0, 0, size[1] - rail]) cube([size[0], rise + eps, rail]);
    cube([rail, rise + eps, size[1]]);
    translate([size[0] - rail, 0, 0]) cube([rail, rise + eps, size[1]]);
  }
}

module breadboard_holder() {
  clearance = 0.6;
  wall_t = 2;
  hook_depth = breadboard_depth + 2;
  lip_depth = 1.4;
  x0 = breadboard_local_x - clearance - wall_t;
  z0 = breadboard_local_z - clearance - wall_t;
  held_w = breadboard_length + 2 * clearance + 2 * wall_t;
  held_h = breadboard_height + 2 * clearance + 2 * wall_t;

  // Low rails keep the board aligned without covering the power rails.
  translate([x0, plate_t - eps, z0]) cube([held_w, 4, wall_t]);
  translate([x0, plate_t - eps, z0 + held_h - wall_t])
    cube([held_w, 4, wall_t]);

  // Parametric end hooks. Set breadboard_length to the measured value.
  for (x = [x0, x0 + held_w - wall_t]) {
    translate([x, plate_t - eps, z0]) cube([wall_t, hook_depth, held_h]);
  }
  translate([x0, plate_t + hook_depth - lip_depth, z0])
    cube([wall_t + 1.5, lip_depth, held_h]);
  translate([x0 + held_w - wall_t - 1.5,
             plate_t + hook_depth - lip_depth,
             z0])
    cube([wall_t + 1.5, lip_depth, held_h]);
}

module wire_duct() {
  // Low divider; wiring may bend forward into the remaining enclosure depth.
  translate([181.5, plate_t - eps, 20]) cube([2, 8, 46]);
  translate([195, plate_t - eps, 20]) cube([2, 8, 46]);
  translate([181.5, plate_t - eps, 20]) cube([15.5, 4, 2]);
}

module plate_slot_cuts() {
  // Breadboard strap / adjustable-stop slots.
  for (x = [42, 156]) {
    for (z = [78, 144]) {
      translate([x, -eps, z]) slot_through_y(18, 3.6, plate_t + 2 * eps);
    }
  }

  // Universal board tie-down / sliding-edge-clip slots.
  for (slot_data = [
    [37, 20], [37, 65],
    [105, 19], [105, 64],
    [158, 19], [158, 64]
  ]) {
    translate([slot_data[0], -eps, slot_data[1]])
      slot_through_y(16, 3.6, plate_t + 2 * eps);
  }
}

module mounting_plate() {
  union() {
    difference() {
      rounded_xz_prism([plate_w, plate_t, plate_h], 3);

      // Clearance around the four full-depth lid posts.
      for (p = post_xz) {
        translate([p[0] - plate_x, -eps, p[1] - plate_z])
          cylinder_y(plate_t + 2 * eps, 8.8);
      }

      plate_slot_cuts();
    }

    breadboard_holder();

    // pH board, ADS1115 and INA3221 universal edge envelopes.
    tray_outline([ph_board_local_x - 1, ph_board_local_z - 1],
                 [ph_board_w + 2, ph_board_h + 2]);
    tray_outline([ads_local_x, ads_local_z],
                 [ads_envelope_w, ads_envelope_h]);
    tray_outline([ina_local_x, ina_local_z],
                 [ina_envelope_w, ina_envelope_h]);
    wire_duct();
  }
}

// Rear perimeter bridges permanently join the mounting plate to the enclosure.
// They preserve most of the 5 mm rear cable gap while making one printable body.
module integrated_plate_bridges() {
  bridge_depth = plate_y - back_t + 2 * eps;
  bridge_w = 4;

  // Left and right vertical bridge rails.
  translate([plate_x, back_t - eps, plate_z])
    cube([bridge_w, bridge_depth, plate_h]);
  translate([plate_x + plate_w - bridge_w, back_t - eps, plate_z])
    cube([bridge_w, bridge_depth, plate_h]);

  // Upper and lower bridge rails.
  translate([plate_x, back_t - eps, plate_z])
    cube([plate_w, bridge_depth, bridge_w]);
  translate([plate_x, back_t - eps, plate_z + plate_h - bridge_w])
    cube([plate_w, bridge_depth, bridge_w]);

  // Two small centre pads reduce flex without closing the cable cavity.
  for (xz = [[case_w / 2, 74], [case_w / 2, 136]]) {
    translate([xz[0] - 6, back_t - eps, xz[1] - 6])
      cube([12, bridge_depth, 12]);
  }
}

// Single printable shell: enclosure + permanent sensor mounting plate + holders.
// Lid, BNC plate and optical head intentionally remain separate service parts.
module one_piece_enclosure_body() {
  union() {
    enclosure_body();
    translate([plate_x, plate_y, plate_z]) mounting_plate();
    integrated_plate_bridges();
  }
}

// ---------- Coloured electronics references (not printable parts) ----------

module breadboard_mock() {
  color([0.94, 0.94, 0.91, 0.92])
    rounded_xz_prism(
      [breadboard_length, breadboard_depth, breadboard_height],
      2
    );

  // Central terminal-strip gap and power-rail references.
  color([0.45, 0.45, 0.45, 0.55])
    translate([2, breadboard_depth + 0.05, breadboard_height / 2 - 1])
      cube([breadboard_length - 4, 0.5, 2]);
  color([0.85, 0.15, 0.15, 0.65])
    translate([3, breadboard_depth + 0.1, 5])
      cube([breadboard_length - 6, 0.5, 0.8]);
  color([0.12, 0.35, 0.85, 0.65])
    translate([3, breadboard_depth + 0.1, breadboard_height - 6])
      cube([breadboard_length - 6, 0.5, 0.8]);
}

module pico2w_mock() {
  header_height = 6;
  board_y = header_height;

  color([0.10, 0.58, 0.48, 0.96])
    translate([0, board_y, 0])
      rounded_xz_prism([pico_w, pico_pcb_t, pico_h], 1.5);

  // Header rows.
  color([0.16, 0.16, 0.16, 0.95]) {
    translate([1.5, 0, 1]) cube([pico_w - 3, header_height, 2]);
    translate([1.5, 0, pico_h - 3]) cube([pico_w - 3, header_height, 2]);
  }

  // Micro-USB reference at the right-hand end.
  color([0.72, 0.74, 0.77, 1])
    translate([pico_w - 1, board_y - 1.5, pico_h / 2 - 4])
      cube([6, 5, 8]);

  // Antenna keep-out volume at the end opposite USB.
  color([0.95, 0.55, 0.08, 0.32])
    translate([0, board_y - 1, (pico_h - pico_antenna_keepout_h) / 2])
      cube([pico_antenna_keepout_w, 10,
            pico_antenna_keepout_h]);
}

module ph_board_mock() {
  color([0.14, 0.43, 0.73, 0.92])
    rounded_xz_prism([ph_board_w, 2, ph_board_h], 1.5);

  // Female BNC socket, about 21 mm beyond the PCB in the official drawing.
  color([0.72, 0.74, 0.76, 1])
    translate([-21, 5, ph_board_h / 2]) cylinder_x(21, 14);

  // PH2.0 connector service reference.
  color([0.92, 0.92, 0.88, 1])
    translate([ph_board_w - 6, 2, ph_board_h / 2 - 5])
      cube([8, 8, 10]);
}

module ads1115_mock() {
  color([0.16, 0.38, 0.74, 0.92])
    rounded_xz_prism([32, 4, 32], 1.5);
}

module ina3221_mock() {
  color([0.48, 0.27, 0.68, 0.92])
    rounded_xz_prism([38.6, 4, 32], 1.5);
  color([0.78, 0.78, 0.78, 1]) {
    for (z = [6, 14, 22]) {
      translate([8, 4, z]) cube([22, 3, 4]);
    }
  }
}

module electronics_references() {
  bread_y = plate_t + 0.8;
  pico_local_x = breadboard_local_x + breadboard_length - pico_w - 1;
  pico_local_z = breadboard_local_z + (breadboard_height - pico_h) / 2;

  translate([breadboard_local_x, bread_y, breadboard_local_z])
    breadboard_mock();
  translate([
    pico_local_x,
    bread_y + breadboard_depth,
    pico_local_z
  ]) pico2w_mock();

  translate([ph_board_local_x, plate_t + 0.8, ph_board_local_z])
    ph_board_mock();
  translate([ads_local_x + 2, plate_t + 0.8, ads_local_z + 2])
    ads1115_mock();
  translate([ina_local_x + 1.7, plate_t + 0.8, ina_local_z + 2])
    ina3221_mock();

  // Forward cable-bend envelope for INA3221.
  color([0.48, 0.27, 0.68, 0.16])
    translate([ina_local_x, plate_t + ina_envelope_d, ina_local_z])
      cube([ina_envelope_w, 25, ina_envelope_h]);

  reference_label("BREADBOARD 800",
                  [plate_w / 2, bread_y + breadboard_depth + 1,
                   breadboard_local_z + 8], 5.5);
  reference_label("PICO 2 W",
                  [pico_local_x + pico_w / 2,
                   bread_y + breadboard_depth + 8,
                   pico_local_z + pico_h / 2], 4);
  reference_label("pH",
                  [ph_board_local_x + ph_board_w / 2,
                   plate_t + ph_board_stack + 1,
                   ph_board_local_z + ph_board_h / 2], 5);
  reference_label("ADS1115",
                  [ads_local_x + ads_envelope_w / 2,
                   plate_t + 6,
                   ads_local_z + ads_envelope_h / 2], 4);
  reference_label("INA3221",
                  [ina_local_x + ina_envelope_w / 2,
                   plate_t + 10,
                   ina_local_z + ina_envelope_h / 2], 4);
}

module electronics_plate_assembly() {
  color([0.60, 0.63, 0.66, 1]) mounting_plate();
  if (show_reference_parts) electronics_references();
}

// ---------- TCS34725 optical head ----------

module optical_head_body() {
  difference() {
    rounded_xz_prism([optical_w, optical_d, optical_h], 4);

    // Rear-open cavity.
    translate([optical_wall, optical_wall, optical_wall])
      rounded_xz_prism(
        [optical_w - 2 * optical_wall,
         optical_d - optical_wall + eps,
         optical_h - 2 * optical_wall],
        2
      );

    // Large front window lets the PCB approach the aquarium glass.
    translate([
      (optical_w - optical_window_w) / 2,
      -eps,
      (optical_h - optical_window_h) / 2
    ]) cube([optical_window_w,
             optical_wall + 2 * eps,
             optical_window_h]);

    // Two M3 lock slots for the adjustable carrier.
    for (z = [7, optical_h - 7]) {
      translate([-eps, optical_wall + optical_travel / 2, z])
        rotate([0, 90, 0])
          hull() {
            translate([0, -optical_travel / 2, 0]) cylinder(h = optical_w + 2 * eps, d = 3.4);
            translate([0, optical_travel / 2, 0]) cylinder(h = optical_w + 2 * eps, d = 3.4);
          }
    }
  }

  // Longitudinal carrier guide rails.
  for (x = [5, optical_w - 7]) {
    for (z = [5, optical_h - 7]) {
      translate([x, optical_wall - eps, z])
        cube([2, optical_travel + 10, 2]);
    }
  }
}

module tcs_carrier() {
  difference() {
    rounded_xz_prism(
      [tcs_carrier_w, tcs_carrier_t, tcs_carrier_h],
      2
    );

    // Optical aperture; offset parameters accommodate different PCB layouts.
    translate([
      tcs_carrier_w / 2 + tcs_sensor_offset_x,
      -eps,
      tcs_carrier_h / 2 + tcs_sensor_offset_z
    ]) cylinder_y(tcs_carrier_t + 2 * eps, 14);

    // Cable exit notch.
    translate([tcs_carrier_w - 8, -eps, tcs_carrier_h - 7])
      cube([9, tcs_carrier_t + 2 * eps, 8]);
  }

  // Four shallow board edge clips.
  for (x = [1, tcs_carrier_w - 3]) {
    translate([x, -2.2, 3]) cube([2, 2.3, tcs_carrier_h - 6]);
  }
}

module optical_gasket_preview() {
  color([0.10, 0.10, 0.10, 0.72])
    translate([(optical_w - 42) / 2, -2, (optical_h - 36) / 2])
      xz_frame([42, 36], [32, 28], 2, 4, 2);
}

module tcs_board_mock() {
  color([0.18, 0.38, 0.72, 0.94])
    rounded_xz_prism(
      [tcs_reference_w, tcs_reference_stack, tcs_reference_h],
      1.5
    );

  color([0.92, 0.92, 0.92, 1])
    translate([
      tcs_reference_w / 2 - 2,
      -0.8,
      tcs_reference_h / 2 - 2
    ]) cube([4, 1, 4]);
}

module optical_reference_scene() {
  glass_w = 72;
  glass_h = 90;
  gasket_t = 2;
  card_w = 40;  // visual placeholder only
  card_h = 65;  // visual placeholder only

  // Aquarium glass.
  color([0.35, 0.80, 0.92, 0.24])
    translate([
      (optical_w - glass_w) / 2,
      -gasket_t - aquarium_glass_thickness,
      (optical_h - glass_h) / 2
    ]) cube([glass_w, aquarium_glass_thickness, glass_h]);

  // Ammonia Alert placeholder on the wet side of the glass.
  color([0.92, 0.92, 0.88, 0.50])
    translate([
      (optical_w - card_w) / 2,
      -gasket_t - aquarium_glass_thickness - 1,
      (optical_h - card_h) / 2
    ]) cube([card_w, 1, card_h]);

  color([0.88, 0.72, 0.18, 0.75])
    translate([
      optical_w / 2,
      -gasket_t - aquarium_glass_thickness - 1.2,
      optical_h / 2
    ]) cylinder_y(1.4, 24);
}

module optical_head_assembly(show_scene = true, cutaway = false) {
  color([0.12, 0.12, 0.14, 0.45]) {
    if (cutaway) {
      difference() {
        optical_head_body();
        translate([optical_w / 2, -eps, -eps])
          cube([optical_w / 2 + eps,
                optical_d + 2 * eps,
                optical_h + 2 * eps]);
      }
    } else {
      optical_head_body();
    }
  }
  optical_gasket_preview();

  // Replaceable 0° / 5° carrier wedge.
  translate([
    optical_w / 2,
    optical_sensor_gap + tcs_reference_stack,
    optical_h / 2
  ])
    rotate([0, 0, tcs_wedge_angle])
      translate([-tcs_carrier_w / 2, 0, -tcs_carrier_h / 2])
        color([0.78, 0.45, 0.12, 1]) tcs_carrier();

  if (show_reference_parts) {
    translate([
      optical_w / 2,
      optical_sensor_gap,
      optical_h / 2
    ])
      rotate([0, 0, tcs_wedge_angle])
        translate([-tcs_reference_w / 2, 0, -tcs_reference_h / 2])
          tcs_board_mock();
  }

  if (show_scene) optical_reference_scene();
}

// ---------- Wet sensor reference geometry ----------

module ds18b20_reference() {
  color([0.72, 0.74, 0.76, 1]) cylinder(h = 35, d = 6);
  color([0.20, 0.20, 0.20, 0.9])
    translate([0, 0, 35]) cylinder(h = 35, d = 4);
}

module ph_probe_reference() {
  // Shaft and handle use the official SEN0161-V2 drawing dimensions.
  color([0.88, 0.88, 0.84, 1]) cylinder(h = 62, d = 12.2);
  color([0.18, 0.18, 0.20, 1])
    translate([0, 0, 62]) cylinder(h = 29.2, d = 15.2);
  color([0.75, 0.75, 0.78, 0.45])
    translate([0, 0, 0]) cylinder(h = 46, d = 19.5);
}

module float_switch_reference() {
  // Simplified 5CFS-YZ-1 installed envelope.
  color([0.72, 0.74, 0.76, 1]) {
    rotate([0, 90, 0]) cylinder(h = 31, d = 16);
    translate([30, 0, 0]) rotate([0, 90, 0]) cylinder(h = 55, d = 5);
  }
  color([0.18, 0.18, 0.20, 0.92])
    translate([58, 0, 0]) rotate([0, 90, 0]) cylinder(h = 27, d = 17.5);
  color([0.90, 0.45, 0.10, 0.16])
    translate([26, -30, -30]) cube([60, 60, 60]);
}

module wet_sensor_reference_group() {
  translate([0, 0, 0]) ds18b20_reference();
  translate([35, 0, 0]) ph_probe_reference();
  translate([75, 0, 45]) float_switch_reference();
}

// ---------- Assembly views ----------

module installed_electronics() {
  translate([plate_x, plate_y, plate_z]) electronics_plate_assembly();
}

module main_assembly(lid_angle = 105) {
  color([0.72, 0.74, 0.76, 0.28]) enclosure_body();
  installed_electronics();

  // Visual hinge about the upper edge; the actual printable lid is removable.
  translate([0, case_d, case_h])
    rotate([lid_angle, 0, 0])
      translate([0, 0, -case_h]) {
        color([0.72, 0.74, 0.76, 0.42]) enclosure_lid();
        lid_gasket_preview();
      }

  // BNC plate preview on the left wall.
  color([0.30, 0.32, 0.35, 1])
    translate([-2.4, 5, 22]) printable_bnc_plate();
}

module one_piece_preview() {
  // Ghosted shell keeps the permanently integrated plate visible in Preview.
  %enclosure_body();
  color([0.60, 0.63, 0.66, 1])
    translate([plate_x, plate_y, plate_z]) mounting_plate();
  color([0.92, 0.48, 0.10, 0.75]) integrated_plate_bridges();

  if (show_reference_parts) {
    translate([plate_x, plate_y, plate_z]) electronics_references();
  }
}

module exploded_assembly() {
  color([0.72, 0.74, 0.76, 0.72]) enclosure_body();

  translate([plate_x, case_d + 30, plate_z]) electronics_plate_assembly();

  color([0.72, 0.74, 0.76, 0.65])
    translate([0, case_d + 70, 0]) enclosure_lid();
  translate([0, case_d + 70, 0]) lid_gasket_preview();

  color([0.30, 0.32, 0.35, 1])
    translate([-18, 18, 22]) printable_bnc_plate();
}

module section_view() {
  intersection() {
    main_assembly(105);
    translate([-eps, -30, -eps])
      cube([case_w / 2 + eps, case_d + 150, case_h + 2 * eps]);
  }
}

// ---------- Top-level selector ----------

if (selected_part == "assembly") {
  main_assembly(105);
  translate([case_w + 25, 0, 78]) optical_head_assembly(true);
  if (show_wet_sensor_references) {
    translate([case_w + 100, 0, 0]) wet_sensor_reference_group();
  }
} else if (selected_part == "one_piece_preview") {
  one_piece_preview();
} else if (selected_part == "one_piece_body") {
  one_piece_enclosure_body();
} else if (selected_part == "exploded") {
  exploded_assembly();
  translate([case_w + 25, 0, 78]) optical_head_assembly(true);
  if (show_wet_sensor_references) {
    translate([case_w + 100, 0, 0]) wet_sensor_reference_group();
  }
} else if (selected_part == "section") {
  section_view();
} else if (selected_part == "electronics_layout") {
  electronics_plate_assembly();
} else if (selected_part == "optical_assembly") {
  optical_head_assembly(true, false);
} else if (selected_part == "optical_section") {
  optical_head_assembly(true, true);
} else if (selected_part == "body") {
  enclosure_body();
} else if (selected_part == "lid") {
  enclosure_lid();
} else if (selected_part == "mounting_plate") {
  mounting_plate();
} else if (selected_part == "optical_head") {
  optical_head_body();
} else if (selected_part == "tcs_carrier") {
  tcs_carrier();
} else if (selected_part == "bnc_plate") {
  printable_bnc_plate();
} else if (selected_part == "wet_sensor_references") {
  wet_sensor_reference_group();
} else {
  assert(false, str("Unknown selected_part: ", selected_part));
}
