SpecForge
=========

Design APIs, attach processing rules, and generate OpenAPI/AsyncAPI specs, runnable Spring Boot / Camel code
and architecture diagrams. Everything runs on this computer; nothing is sent anywhere.

Start it
--------
Windows:  unzip, then double-click SpecForge\SpecForge.exe
Linux:    tar -xzf SpecForge-*-linux-x64.tar.gz, then run SpecForge/bin/SpecForge
macOS:    unzip, then open SpecForge.app (first time: right-click > Open, as it is not signed)
Jar:      with Java 21 or later installed: start-specforge.cmd (Windows) or ./start-specforge.sh

A window shows SpecForge's log, and your browser opens at http://localhost:8080. Keep the window open while
you use SpecForge; close it, or press Ctrl+C, to stop it.

Your projects
-------------
Saved in the .specforge folder in your home folder (C:\Users\<you>\.specforge on Windows,
~/.specforge on Linux and macOS). Back that folder up to keep your projects; delete it to start again.

Options
-------
Add them after the program name (or in a shortcut):
  --server.port=8090             use another port, if 8080 is taken
  --specforge.data-dir=D:\specs   keep the projects somewhere else
  --specforge.open-browser=false don't open the browser

SpecForge only listens on this computer (127.0.0.1), so other computers can't reach it.

User guide: in the app (User guide in the top bar), or https://github.com/sameerumralkar/SpecForge
