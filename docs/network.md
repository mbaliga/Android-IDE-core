# What leaves this phone

Fonebrew has no server and no analytics. Each of these starts only when you do what it says.

This file is written from `domain/privacy/NetworkUses.kt`, the same list the app shows under Settings, About. `NetworkUsesTest` fails the build when code that can open a connection isn't on it, and `NothingLeavesTest` starts the app on an Android emulator, uses it, and reads Android's own count of what it sent.

## To the internet

### A cloud model answers

- When: You send a message, or start a loop or the agent, with a cloud model picked. Rewording what you wrote, shortening or summing up a chat, and an answer from Search go to it too, when it is the one picked for that. So does the start of up to 40 chats when you tidy up with it. A loop you gave a time and a spending limit starts by itself.
- To: The provider you added, at its address in Settings, Models.
- What: Your message, the earlier messages and files the answer needs, and your key for that provider.

### A cloud model makes a picture

- When: You ask for a picture with a cloud picture model picked.
- To: The picture provider you added.
- What: What you asked for, and your key for that provider.

### A cloud model makes a 3D object

- When: You ask for an object with a cloud 3D provider picked. Fonebrew then asks how it is going until it is done, also after you reopen the app.
- To: The 3D provider you added. The finished file is only taken from that provider's own address.
- What: What you asked for, and your key for that provider.

### A cloud provider makes a video

- When: You ask for a video and tap the button with its price. Fonebrew then asks how it is going until it is done, also after you reopen the app.
- To: The video provider you added, and the address it gives for the finished file, which doesn't get your key.
- What: What you asked for, the picture it starts from if you chose one, and your key for that provider.

### Which models a provider has

- When: You tap to see a provider's models while adding it.
- To: That provider.
- What: Your key for it.

### A model downloads

- When: You tap Download or Resume. On a connection that counts how much you use, Fonebrew says how big it is and asks first.
- To: The address shown for that model, mostly huggingface.co and the file servers it points to, or an address you typed.
- What: The name of the file, and when a download goes on, where it stopped and which version of the file that was. Nothing about you.

### A newer list of models

- When: You ask for it under Models and tap Go online.
- To: raw.githubusercontent.com, or the address you set.
- What: Nothing about you.

### A newer list of free tiers

- When: You ask for it, or open that page after turning on automatic updates there.
- To: raw.githubusercontent.com, or the address you set.
- What: Nothing about you.

### Your Git host

- When: You connect one, then browse, clone, pull, push, publish, back up, bring your chats and loops back, run its builds or get a build from it. Backing up can also run by itself once a day or week, if you turn that on for the host. Before your chats go there, Fonebrew asks the host who can read the repository. The agent asks you before it pulls or pushes.
- To: The host you added.
- What: Your sign-in for that host, and the files and messages you push.

### A computer you connect to

- When: You open a remote session or run something on a computer you added.
- To: That computer.
- What: What you type and run there. Its identity is checked before any sign-in.

### A page you point to

- When: You give a web address to make a loop from.
- To: That address.
- What: Only the request for the page.

### A loop with a web step

- When: You start a loop that has one. Its sites are listed before it starts, and it can reach no others. One that runs by itself stops and asks you first.
- To: The sites on that list.
- What: What that step says it sends. Never a key or a cookie.

## To your own devices

### A model server of your own

- When: You add one under Settings, Models, then see its models, send it a message, or start a loop or the agent with it picked.
- To: The address you typed, on this phone or on your own network. Fonebrew uses an address that starts with http:// for nothing else.
- What: Your message, the earlier messages and files the answer needs, and a key if you gave one. At an address that starts with http://, anyone on that network could read them.

### A paired Kindle

- When: You set one up, or turn on Workdeck for it.
- To: The Kindle, over your own Wi-Fi. Its setup files come from the address shown.
- What: What Workdeck shows there.

### Your watch

- When: You ask something from the watch app.
- To: The watch paired with this phone, through Google Play services.
- What: Your question, the answer, and the task and loop lists the watch shows.

## Stays on this phone

### Pages drawn inside Fonebrew

- When: You open the chat map or a 3D object, or preview a page your project serves.
- To: This phone only. A preview is your own page, so if it opens a live connection itself, it does here too.
- What: Nothing from Fonebrew.

## Handed to another app

### Commands that run on this phone

- When: You, the agent or a loop runs one. The agent asks you first, except for one thing: if you let it work without asking, it runs the test command you gave it by itself.
- To: Whatever that command itself connects to.
- What: Whatever that command itself sends. One that runs inside Fonebrew can read what Fonebrew keeps, so there the agent always asks before it tests code that has changed.

### Copies kept in a folder

- When: You make a copy, or turn on copies by themselves, and pick the folder.
- To: The app that owns the folder. If that is a cloud drive, it uploads the copy.
- What: The copy you chose to keep there.

### Links and sharing

- When: You tap a link or share something.
- To: The browser or app you pick.
- What: The link, or what you shared.

### The phone's own speech

- When: You dictate, talk, have an answer read aloud, or attach a video with sound.
- To: Android's speech on this phone. Fonebrew asks for the offline kind only. Android may fetch a language pack itself.
- What: Nothing from Fonebrew.

### Gemini Nano, built into some phones

- When: You ask whether this phone has it, or pick it to answer.
- To: Android's own service on this phone. Android may fetch the model itself.
- What: Your message, to that service on this phone.

## What isn't here

No analytics, crash reports, advertising, account or update check. If Fonebrew crashes, the report stays on the phone unless you share it. The foss build has no Google library, so it has no watch link and no Gemini Nano.
