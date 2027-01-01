title "Evening"
when power.plugged as p
volume.set level: 20
phone.notify title: "Evening" text: "Charging from ${p.level}%. Sound down to 20."
