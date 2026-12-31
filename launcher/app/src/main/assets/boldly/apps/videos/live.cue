// Each one asks a capability now and again while its screen is open.
link: {read: "media.status", every: 30000}
carry: {read: "media.resume", with: {limit: 12}, every: 30000}
new: {read: "media.latest", with: {limit: 20}, every: 300000}
// ahead: read once when Videos opens, so these screens open full too.
films: {read: "media.list", with: {type: "movie", limit: 300}, every: 600000, ahead: true}
series: {read: "media.list", with: {type: "series", limit: 300}, every: 600000, ahead: true}
// The series picked on the Series screen.
episodes: {read: "media.list", with: {series: "/state/show/id"}, every: 60000}
