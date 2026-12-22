// Fyne arm of the desktop benchmark: same records, filter and detail pane as the other apps.
package main

import (
	_ "embed"
	"encoding/json"
	"fmt"
	"image"
	"os"
	"strings"
	"sync/atomic"
	"time"

	"fyne.io/fyne/v2"
	"fyne.io/fyne/v2/app"
	"fyne.io/fyne/v2/canvas"
	"fyne.io/fyne/v2/container"
	"fyne.io/fyne/v2/widget"
)

//go:embed records.json
var data []byte

type rec struct {
	Name    string `json:"name"`
	Email   string `json:"email"`
	Company string `json:"company"`
	City    string `json:"city"`
	Notes   string `json:"notes"`
}

func mark(n string) { fmt.Printf("BENCH %s_epoch_ms=%d\n", n, time.Now().UnixMilli()) }

func main() {
	var all, shown []rec
	if err := json.Unmarshal(data, &all); err != nil {
		panic(err)
	}
	a := app.New()
	w := a.NewWindow("Records")
	q := widget.NewEntry()
	q.SetPlaceHolder("Filter")
	d := make([]*widget.Label, 5)
	box := container.NewVBox()
	for i := range d {
		d[i] = widget.NewLabel("")
		box.Add(d[i])
	}
	list := widget.NewList(
		func() int { return len(shown) },
		func() fyne.CanvasObject { return widget.NewLabel("template name") },
		func(i widget.ListItemID, o fyne.CanvasObject) { o.(*widget.Label).SetText(shown[i].Name) })
	list.OnSelected = func(i widget.ListItemID) {
		r := shown[i]
		for k, v := range []string{r.Name, r.Email, r.Company, r.City, r.Notes} {
			d[k].SetText(v)
		}
	}
	refill := func() {
		s := strings.ToLower(q.Text)
		shown = shown[:0]
		for _, r := range all {
			if s == "" || strings.Contains(strings.ToLower(r.Name), s) {
				shown = append(shown, r)
			}
		}
		list.UnselectAll()
		list.Refresh()
	}
	q.OnChanged = func(string) { refill() }
	var done int32
	probe := canvas.NewRaster(func(w, h int) image.Image {
		if atomic.CompareAndSwapInt32(&done, 0, 1) {
			mark("first_frame")
		}
		return image.NewRGBA(image.Rect(0, 0, 1, 1))
	})
	probe.SetMinSize(fyne.NewSize(1, 1))
	refill()
	w.SetContent(container.NewBorder(nil, nil,
		container.NewBorder(q, nil, nil, nil, container.NewGridWrap(fyne.NewSize(360, 540), list)),
		nil, container.NewVBox(box, probe)))
	w.Resize(fyne.NewSize(900, 600))
	if os.Getenv("BENCH") != "" {
		go func() {
			time.Sleep(6 * time.Second)
			qs := []string{"a", "an", "ann", "o", "or", "", "ch", "e", "el", "k"}
			// One filter per frame (Fyne paints at 60 fps), each laid out and painted before the next.
			for i := 0; i <= 50; i++ {
				if i < 50 {
					q.SetText(qs[i%10])
				} else {
					q.SetText("")
				}
				time.Sleep(17 * time.Millisecond)
			}
			time.Sleep(50 * time.Millisecond)
			mark("filtered")
		}()
	}
	w.ShowAndRun()
}
