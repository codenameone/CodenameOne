package main

import (
	"fmt"
	"net/http"
	"strconv"
	"sync/atomic"

	"github.com/gin-gonic/gin"
)

type Address struct {
	Street     string `json:"street" binding:"required"`
	City       string `json:"city" binding:"required"`
	Region     string `json:"region" binding:"required"`
	PostalCode string `json:"postalCode" binding:"required"`
	Country    string `json:"country" binding:"required"`
}
type OrderLine struct {
	Sku         string  `json:"sku" binding:"required"`
	Description string  `json:"description" binding:"required"`
	Quantity    int     `json:"quantity" binding:"min=1"`
	UnitPrice   float64 `json:"unitPrice"`
}
type NewOrder struct {
	Customer string      `json:"customer" binding:"required"`
	Email    string      `json:"email" binding:"required"`
	Address  Address     `json:"address" binding:"required"`
	Lines    []OrderLine `json:"lines" binding:"required,dive"`
}
type Order struct {
	ID       uint64      `json:"id"`
	Customer string      `json:"customer"`
	Email    string      `json:"email"`
	Address  Address     `json:"address"`
	Lines    []OrderLine `json:"lines"`
	Total    float64     `json:"total"`
}

var store []Order
var ids atomic.Uint64

func total(lines []OrderLine) (t float64) {
	for _, l := range lines {
		t += float64(l.Quantity) * l.UnitPrice
	}
	return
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
	gin.SetMode(gin.ReleaseMode)
	r := gin.New()
	r.Use(gin.Recovery())
	r.POST("/orders", func(c *gin.Context) {
		var n NewOrder
		if err := c.ShouldBindJSON(&n); err != nil {
			c.String(http.StatusBadRequest, err.Error())
			return
		}
		c.JSON(http.StatusOK, Order{ids.Add(1), n.Customer, n.Email, n.Address, n.Lines, total(n.Lines)})
	})
	r.GET("/orders/:id", func(c *gin.Context) {
		id, err := strconv.Atoi(c.Param("id"))
		if err != nil || id < 1 || id > len(store) {
			c.Status(http.StatusNotFound)
			return
		}
		c.JSON(http.StatusOK, store[id-1])
	})
	r.GET("/orders", func(c *gin.Context) {
		limit, err := strconv.Atoi(c.DefaultQuery("limit", "20"))
		if err != nil {
			limit = 20
		}
		limit = max(0, min(limit, len(store)))
		c.JSON(http.StatusOK, store[:limit])
	})
	r.GET("/hello", func(c *gin.Context) { c.JSON(http.StatusOK, gin.H{"message": "Hello, v1"}) })
	r.Run("127.0.0.1:18080")
}
