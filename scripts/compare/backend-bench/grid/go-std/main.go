package main

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strconv"
	"sync/atomic"
)

type Address struct {
	Street     string `json:"street"`
	City       string `json:"city"`
	Region     string `json:"region"`
	PostalCode string `json:"postalCode"`
	Country    string `json:"country"`
}
type OrderLine struct {
	Sku         string  `json:"sku"`
	Description string  `json:"description"`
	Quantity    int     `json:"quantity"`
	UnitPrice   float64 `json:"unitPrice"`
}
type NewOrder struct {
	Customer string      `json:"customer"`
	Email    string      `json:"email"`
	Address  Address     `json:"address"`
	Lines    []OrderLine `json:"lines"`
}
type Order struct {
	ID       uint64      `json:"id"`
	Customer string      `json:"customer"`
	Email    string      `json:"email"`
	Address  Address     `json:"address"`
	Lines    []OrderLine `json:"lines"`
	Total    float64     `json:"total"`
}

var store []Order // ids 1..1000 in order
var ids atomic.Uint64

func total(lines []OrderLine) (t float64) {
	for _, l := range lines {
		t += float64(l.Quantity) * l.UnitPrice
	}
	return
}

func respond(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json")
	json.NewEncoder(w).Encode(v)
}

func main() {
	for i := uint64(1); i <= 1000; i++ {
		lines := make([]OrderLine, 20)
		for j := range lines {
			lines[j] = OrderLine{fmt.Sprintf("SKU-WIDGET-%d", i*20+uint64(j)), fmt.Sprintf("Widget number %d of order %d", j, i), 1 + j%5, 9.5 + float64(j)}
		}
		store = append(store, Order{i, fmt.Sprintf("Customer %d", i), fmt.Sprintf("customer%d@example.com", i), Address{"1 Main Street", "Springfield", "IL", "62701", "US"}, lines, total(lines)})
	}
	ids.Store(1000)
	mux := http.NewServeMux()
	mux.HandleFunc("POST /orders", func(w http.ResponseWriter, r *http.Request) {
		var n NewOrder
		if json.NewDecoder(r.Body).Decode(&n) != nil {
			http.Error(w, "bad json", 400)
			return
		}
		for _, l := range n.Lines {
			if l.Sku == "" || l.Quantity < 1 {
				http.Error(w, "sku must not be empty and quantity must be at least 1", 400)
				return
			}
		}
		respond(w, Order{ids.Add(1), n.Customer, n.Email, n.Address, n.Lines, total(n.Lines)})
	})
	mux.HandleFunc("GET /orders/{id}", func(w http.ResponseWriter, r *http.Request) {
		id, err := strconv.Atoi(r.PathValue("id"))
		if err != nil || id < 1 || id > len(store) {
			http.NotFound(w, r)
			return
		}
		respond(w, store[id-1])
	})
	mux.HandleFunc("GET /orders", func(w http.ResponseWriter, r *http.Request) {
		limit := 20
		if s := r.URL.Query().Get("limit"); s != "" {
			limit, _ = strconv.Atoi(s)
		}
		limit = max(0, min(limit, len(store)))
		respond(w, store[:limit])
	})
	mux.HandleFunc("GET /hello", func(w http.ResponseWriter, r *http.Request) { respond(w, map[string]string{"message": "Hello, v1"}) })
	http.ListenAndServe("127.0.0.1:18080", mux)
}
