// Values: {from: source, do: kind}. "a|b" uses the first source that is running.
// Kinds: last, magnitude, heading, tilt, shake, rate, hz, loud, pitch, note, bands,
// devices, device, field, stir, sky, echo, count, scale. Screens show them as /v/<name>.
field: {from: "mag|still", do: "magnitude", of: "magnet"}
heading: {from: "mag|still", do: "heading"}
forward: {from: "motion|mag|still", do: "tilt", axis: "pitch"}
side: {from: "motion|mag|still", do: "tilt", axis: "roll"}
shake: {from: "motion|still", do: "shake"}
rate: {from: "motion", do: "rate"}
hz: {from: "motion", do: "hz"}
lux: {from: "light|still", do: "last", of: "light"}
metal: {from: "mag", do: "scale", of: "field", min: 50, max: 250}
loud: {from: "mic", do: "loud"}
pitch: {from: "mic", do: "pitch"}
note: {from: "mic", do: "note"}
bands: {from: "mic", do: "bands"}
echo: {from: "echo", do: "echo"}
rssi: {from: "wifi", do: "field", path: "link/rssi"}
ssid: {from: "wifi", do: "field", path: "link/ssid"}
stir: {from: "wifi", do: "stir", path: "link/rssi"}
devices: {from: "bt", do: "devices"}
count: {from: "bt", do: "count", of: "devices"}
tracked: {from: "bt", do: "device", address: "/state/target"}
sky: {from: "sky", do: "sky"}
