// Catch-up: how Boldly sorts what's waiting. GUIDE.md, "Catch-up", explains it.
// Notifications are read on this phone only and never sent anywhere.

// Apps catch-up leaves out, by package name ("com.example.app"). Nothing
// from them is shown or kept in the last three days.
hide: []

// The names you go by. A group message with one of them (or that the app
// says mentions or replies to you) comes up with the people.
names: []

// Quiet times: hold things back from catch-up for a while, for example
// {what: "mail", from: "18:00", until: "09:00"}. GUIDE.md lists the rest.
// Calls, codes and anyone in `starred` are never held.
quiet: []
starred: []

// Memory: how many days to keep messages that hold a price, a day or time, a
// promise, a phone number or an address, so you can ask about them later
// (the Remember app, memory.find). 0 is off; turning it off forgets them.
// Kept on this phone only; codes, newsletters and hidden apps never are.
remember: 0
