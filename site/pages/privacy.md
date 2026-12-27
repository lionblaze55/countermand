# Privacy

Countermand doesn't collect anything about you.

- The game plays offline. Its settings, your name tag, your campaign progress and the maps you make are saved
  on your phone or computer and nowhere else.
- The game asks GitHub for the latest release to check for updates, and downloads an update from GitHub when
  you choose to install one. You can turn the check off in Settings.
- Multiplayer has no accounts and no server of ours. On the local network, the devices talk to each other
  directly. With a room code, the players' orders, their name tags and the map are passed on by public
  message relays run by others (broker.emqx.io, broker.hivemq.com, test.mosquitto.org and
  mqtt.eclipseprojects.io). Everything sent is encrypted with a key made from the room code, so the relays
  see only that some device sent some data, and when. Nothing is sent unless you host or join a room.
- There are no ads, analytics, accounts or crash reporters.

This website is hosted on GitHub Pages. GitHub may log visits as described in its own privacy
statement. The download buttons ask the GitHub API for the latest release from your browser.
