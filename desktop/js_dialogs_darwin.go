package main

/*
#cgo CFLAGS: -fobjc-arc
#cgo LDFLAGS: -framework Cocoa -framework WebKit

void installWailsJSDialogs(void);
*/
import "C"

func init() {
	C.installWailsJSDialogs()
}
