from fastapi import FastAPI, HTTPException
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)


class Address(BaseModel):
    street: str
    city: str
    region: str
    postalCode: str
    country: str


class OrderLine(BaseModel):
    sku: str = Field(min_length=1)
    description: str
    quantity: int = Field(ge=1)
    unitPrice: float


class NewOrder(BaseModel):
    customer: str
    email: str
    address: Address
    lines: list[OrderLine]


class Order(BaseModel):
    id: int
    customer: str
    email: str
    address: Address
    lines: list[OrderLine]
    total: float


def total(lines):
    t = 0.0
    for l in lines:
        t += l.quantity * l.unitPrice
    return t


STORE = []
for i in range(1, 1001):
    ls = [OrderLine(sku="SKU-WIDGET-%d" % (i * 20 + j), description="Widget number %d of order %d" % (j, i), quantity=1 + j % 5, unitPrice=9.5 + j) for j in range(20)]
    STORE.append(Order(id=i, customer="Customer %d" % i, email="customer%d@example.com" % i,
                       address=Address(street="1 Main Street", city="Springfield", region="IL", postalCode="62701", country="US"), lines=ls, total=total(ls)))
ids = [1000]


@app.exception_handler(RequestValidationError)
async def invalid(request, exc):
    return JSONResponse(status_code=400, content={"error": "invalid order"})


@app.post("/orders")
async def place(n: NewOrder) -> Order:
    ids[0] += 1
    return Order(id=ids[0], customer=n.customer, email=n.email, address=n.address, lines=n.lines, total=total(n.lines))


@app.get("/orders/{id}")
async def find(id: int) -> Order:
    if id < 1 or id > len(STORE):
        raise HTTPException(status_code=404)
    return STORE[id - 1]


@app.get("/orders")
async def list_orders(limit: int = 20) -> list[Order]:
    return STORE[:max(0, limit)]


@app.get("/hello")
async def hello():
    return {"message": "Hello, v1"}
