.PHONY: develop build dmg

ifeq ($(shell uname -s),Linux)
WEBKIT_FLAGS ?= -tags webkit2_41
endif

develop:
	wails dev -nosyncgomod $(WEBKIT_FLAGS)

build:
	wails build -nosyncgomod $(WEBKIT_FLAGS)

dmg:
	rm -rf Paisa.dmg
	wails build -nosyncgomod
	create-dmg --volname "Paisa" --window-pos 200 120 --window-size 800 400 --icon-size 100  --icon "Paisa.app" 200 190 --app-drop-link 600 185 --hide-extension "Paisa.app" --volicon build/bin/Paisa.app/Contents/Resources/iconfile.icns  "Paisa.dmg" build/bin/Paisa.app
