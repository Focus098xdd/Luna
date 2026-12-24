# Make your own car model

Luna can show your own 3D car. Its four doors, trunk and hood open with the real ones, and its headlights,
fog lights, brake lights, reverse lights and turn signals light up with the real ones.

For that, each of those parts must be **a separate object** in the 3D file. Give the objects the names below and
Luna sets everything up by itself. With other names you tap the parts once, in the app.

## Short version

1. In Blender (free), make each door, the trunk, the hood and each lamp its own object.
2. Name them as in the table.
3. Export as **glTF Binary (.glb)** and copy the file to the phone.
4. In Luna: **Customize → 3D model**, pick the file, check the ticks, turn the car to the view you like, **Use this view**.

## Names

| Part | Name | Lights up or opens when |
|---|---|---|
| Front left door | `door_front_left` | the door is open |
| Front right door | `door_front_right` | the door is open |
| Rear left door | `door_rear_left` | the door is open |
| Rear right door | `door_rear_right` | the door is open |
| Trunk | `trunk` | the trunk is open |
| Hood | `hood` | the hood is open |
| Headlights | `light_head` | low or high beam is on |
| Fog lights | `light_fog` | the fog lights are on |
| Brake and tail lights | `light_brake` | bright when braking, dim while the headlights are on |
| Reverse lights | `light_reverse` | in reverse |
| Left turn signals | `light_turn_left` | blinks with the left signal, and with the hazard lights |
| Right turn signals | `light_turn_right` | blinks with the right signal, and with the hazard lights |

- **Left and right are the car's own**, as seen from the driver's seat. This is the same for left- and right-hand drive.
- Several objects can share a name if you add something behind it: `light_head_left` and `light_head_right`,
  `light_turn_left_front` and `light_turn_left_rear`, or Blender's own `light_brake.001`.
- Capitals, spaces, dots and dashes don't matter: `Door Front-Left` works too.
- All parts are optional. What the model doesn't have just doesn't move or light up.

```
                      front
    light_turn_left              light_turn_right
              light_head, light_fog
                 +-----------+
                 |   hood    |
                 +-----------+
    door_front_left              door_front_right
    door_rear_left               door_rear_right
                 +-----------+
                 |   trunk   |
                 +-----------+
             light_brake, light_reverse
    light_turn_left              light_turn_right
                       rear          (the car from above)
```

## Step by step in Blender

### 1. Get the car in

Start from your own model or one you may use (check its license). **File → Import** reads .fbx, .obj, .glb and more.

Point its nose along **−Y** with the roof at **+Z**: in the front view (numpad 1) you look the car in the face.
Then **Object → Apply → All Transforms**. A model that lies down or faces the wrong way still works: two buttons in Luna turn it.

### 2. Cut out the parts

If a door is part of the body:

1. Select the body and press **Tab** (edit mode), then **3** (faces).
2. Select the door's faces. **L** picks a connected piece under the mouse, **C** paints a selection.
3. Press **P → Selection**. The door is its own object now. **Tab** to leave edit mode.

Do the same for the other doors, trunk, hood and lamps. A lamp is best cut as just the part that glows (the lens or the
LED strip), because the whole object lights up. A door without an inside looks hollow when open; add an inner panel if you want to look in.

### 3. Keep what belongs together

A door usually has more pieces: window, handle, mirror. Either join them (select all, the door last, **Ctrl+J**), or make
them children of the door (select the pieces, then the door, **Ctrl+P → Object (Keep Transform)**). Children move along and can have any name.

The same goes for lamps in a lid: brake lights on the trunk should be children of `trunk`, so they swing up with it. Keep lamps as
objects of their own; joined into the lid, the whole lid would glow.

### 4. Name them

Double-click the object in the **Outliner** (the list at the top right) and type the name from the table. It is the *object's* name
that counts, not that of the mesh (green triangle) or the material.

### 5. Make it light

| | Limit | Good for a phone |
|---|---|---|
| File | 100 MB | under 20 MB |
| Triangles | 1.5 million for .obj and .fbx | under 300,000 |
| Textures | PNG or JPEG | 1024 × 1024 or 2048 × 2048 |

The **Decimate** modifier takes triangles away. Hidden things such as the engine can go.

Use the **Principled BSDF** material; others don't export. For glass, lower **Alpha**. You don't need to make lamps glow
yourself: Luna gives them their light and color, and keeps them dark while they are off.

### 6. Export

**File → Export → glTF 2.0**, with:

- Format: **glTF Binary (.glb)**
- Transform: **+Y Up** on (the default)
- Mesh: **Apply Modifiers** on
- **Compression** off

## Which file type

| Type | Textures | Notes |
|---|---|---|
| **.glb** | yes | The best choice |
| .fbx | no, only colors | Binary only. Text (ASCII) files are not read |
| .obj | no, only colors | Pick its .mtl file together with it to get the colors. Each `o` or `g` name in the file is a part |

## In Luna

1. **Customize → 3D model** and pick the file.
2. A tick at a door or light means it is set up. Tap the name to try it: the door opens, the light shines. Tap it again to close it.
3. Something missing or wrong? Tap its name, then tap the part on the car to add it, or again to take it off.
4. For a door you can choose the edge it hinges on (front, rear, or top for gullwing doors) and how far it opens.
5. **Top**, **Front** and **Rear** or a drag set the view; it becomes the car's picture. From behind you see the brake lights and
   signals, from above all doors.
6. **Use this view** saves it. This takes longer with more doors: Luna makes a picture for every combination of them.

You can change it later with **Change view**. Picking a file with the names from the table again sets it up from scratch.

On the car screen the picture shows while driving. **While parked**, drag the car to turn it in 3D and pinch or use − and + to zoom.
× or a minute without a touch brings the picture back, and so does driving off.

## Try it without a car

Turn on **Settings → Car data → Receive data from the car**, open **Preview** on Luna's home page, and send values from a computer on the
same Wi-Fi with `vehicle-feed-example.py`, using the address and code from that page. The names of all values are in `VEHICLE_FEED.md`.

Many cars don't report everything over Android Auto. It has no message for brake, fog and reverse lights: they come from the vehicle
feed. Without it the reverse lights follow gear R, and the brake lights only show as tail lights.

## If something is wrong

| What you see | Why, and what to do |
|---|---|
| "There is no separate door part here" | The door is still part of the body. Cut it out (step 2) |
| No ticks after picking a named file | The mesh was named, not the object (step 4), or everything was joined into one object |
| The window or mirror stays behind when the door opens | Make it a child of the door, or tap it to add it |
| The left door opens instead of the right | Left and right are the car's own, not as you look at its face |
| The door swings inwards or around the wrong edge | Choose the other hinge edge. If all do it, the car faces the wrong way: use the turn button |
| The whole trunk or bumper glows | The lamp isn't its own object. Cut it out |
| A lamp doesn't show on the picture | It can't be seen from the chosen side, or a door is open: pictures with an open door show no lights. The 3D view does |
| The car is white or grey | .obj without its .mtl, or textures in an .fbx or .obj. Use .glb |
| The file can't be opened | Over 100 MB, over the triangle limit, compressed, or a text .fbx. Export it again as .glb |
