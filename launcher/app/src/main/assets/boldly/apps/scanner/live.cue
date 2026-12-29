// Live sources. {watch: group} starts <group>.watch, then takes new samples every few ms;
// {read: capability, every: ms} asks again on a timer. Only the open screen's sources run,
// and they all stop when you leave the screen. The first use asks your OK, like any capability.
still: {
	watch: "sensors"
	with: {sensors: "magnet,gravity,linear,light", hz: 10}
}
mag: {
	watch: "sensors"
	with: {sensors: "magnet,gravity", hz: 25}
}
motion: {
	watch: "sensors"
	with: {sensors: "linear,gyro,gravity", hz: 50}
}
light: {watch: "sensors", with: {sensors: "light", hz: 10}}
mic: {watch: "sound"}
echo: {
	read: "sound.echo"
	with: {pings: 3, metres: 5}
	every: 2500
}
wifi: {read: "wifi.link", every: 500}
bt: {watch: "bluetooth", every: 500}
sky: {watch: "location", every: 1000}
