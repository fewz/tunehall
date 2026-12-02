Set up this Ubuntu server so an Android music player app can read AND write my music folder over SMB (Samba), at home and away from home through Tailscale. Work step by step, show me each command before running anything with sudo, and stop to ask me when a step needs a decision or my input.

What the app needs:
- An SMB share named `Music` pointing at my music folder, readable and writable by one Samba user (SMB2 or newer only, SMB1 off).
- Write access everywhere in that folder, because the app edits tags inside audio files, writes `Song.lrc` lyrics next to songs, writes playlists to `Music/Playlists/*.m3u8`, and keeps favorites/play counts in `Music/.musicplayer/stats.json`. It saves files by writing `name.tmp` and renaming it over the original, so renaming/overwriting must be allowed.
- Port 445 reachable only from my home network and from Tailscale. Never open it to the internet.

Steps:
1. Find my music folder (ask me if you are not sure; it is probably `~/Music` or under `/home/<user>/Music` or a mounted disk). Show its path, size, owner/group, and permissions (`ls -ld` and a sample of `ls -l`). Check whether Emby is installed/running and which user owns the files it may have created.
2. Pick the Linux user that will own the share (ask me). If some files or folders are owned by another user (for example `emby`) or are not writable by that user, explain the options (add the user to the group + `chmod g+w`, `chown -R`, or `force user` in smb.conf) and ask which I want before changing anything. Do not change ownership of anything without my OK.
3. Install Samba: `sudo apt update && sudo apt install -y samba smbclient`.
4. Back up `/etc/samba/smb.conf` (copy to `smb.conf.bak-<date>`), then:
   - in `[global]` add `server min protocol = SMB2_10` (and keep everything else as it is);
   - add at the end:
     ```
     [Music]
        path = <music folder>
        valid users = <user>
        read only = no
        browseable = yes
        create mask = 0664
        directory mask = 0775
     ```
     (plus `force user = <user>` only if I chose that in step 2).
5. Run `testparm -s` and fix any errors. Then `sudo systemctl enable --now smbd` and `sudo systemctl restart smbd`.
6. Samba password: tell me to run `sudo smbpasswd -a <user>` myself and type the password. Do NOT choose, type, echo, or store the password yourself. Wait until I say it is done.
7. Create the folders the app uses if missing, owned by the share user: `<music folder>/Playlists` and `<music folder>/.musicplayer`.
8. Firewall: check `sudo ufw status`. If ufw is active, allow Samba only from my LAN range (find it from `ip -4 addr`, e.g. 192.168.1.0/24, and confirm with me) and from the Tailscale interface:
   `sudo ufw allow from <lan-range> to any app Samba` and `sudo ufw allow in on tailscale0 to any app Samba`. If ufw is inactive, just tell me; don't enable it without asking.
9. Tailscale: check whether it is installed (`tailscale status`). If not, install it with the official script from https://tailscale.com/install.sh (show me the command first), then run `sudo tailscale up` and give me the login link to open myself. When it's connected, show me the server's Tailscale IPv4 (`tailscale ip -4`) and MagicDNS name. Suggest disabling key expiry for this machine in the Tailscale admin console (I'll do that myself).
10. Test, asking me to type the Samba password when prompted:
    - `smbclient //localhost/Music -U <user> -c 'ls'`
    - write test: `smbclient //localhost/Music -U <user> -c 'mkdir .write-test; rmdir .write-test'`
    - rename test: put a small temp file, rename it, delete it.
11. Show me the LAN IP (`hostname -I`) and remind me to give the server a fixed IP (DHCP reservation in my router).
12. Finish with a short summary I can type into the app:
    - Home address: `smb://<lan-ip>/Music`
    - Tailscale address: `smb://<tailscale-ip>/Music` (or the MagicDNS name)
    - Username: `<user>` (password: the one I set in step 6)
    and list anything you changed (files edited, packages installed, firewall rules) and how to undo each one.

If Emby is running and watches the same folder, leave it alone; just tell me to turn on real-time monitoring in its library settings so it notices the app's edits.
