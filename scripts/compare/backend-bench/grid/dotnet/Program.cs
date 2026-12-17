/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

using System.Text.Json.Serialization;

var builder = WebApplication.CreateSlimBuilder(args);
builder.WebHost.UseUrls("http://127.0.0.1:18080");
builder.Logging.SetMinimumLevel(LogLevel.Warning);
builder.Services.ConfigureHttpJsonOptions(o => o.SerializerOptions.TypeInfoResolverChain.Insert(0, AppJson.Default));
var app = builder.Build();

var store = new List<Order>();
for (long i = 1; i <= 1000; i++)
{
    var lines = new List<OrderLine>();
    for (int j = 0; j < 20; j++)
        lines.Add(new OrderLine("SKU-WIDGET-" + (i * 20 + j), "Widget number " + j + " of order " + i, 1 + j % 5, 9.5 + j));
    store.Add(new Order(i, "Customer " + i, "customer" + i + "@example.com", new Address("1 Main Street", "Springfield", "IL", "62701", "US"), lines, Total(lines)));
}
long ids = 1000;

static double Total(List<OrderLine> lines) { double t = 0; foreach (var l in lines) t += l.Quantity * l.UnitPrice; return t; }

app.MapPost("/orders", (NewOrder n) =>
{
    // .NET 8 minimal APIs have no declarative validation; hand-written checks are the AOT-safe idiom.
    if (n.Customer is null || n.Email is null || n.Address is null || n.Lines is null) return Results.BadRequest();
    foreach (var l in n.Lines)
        if (string.IsNullOrEmpty(l.Sku) || l.Quantity < 1) return Results.BadRequest();
    return Results.Json(new Order(Interlocked.Increment(ref ids), n.Customer, n.Email, n.Address, n.Lines, Total(n.Lines)), AppJson.Default.Order);
});
app.MapGet("/orders/{id}", (long id) => id < 1 || id > store.Count ? Results.NotFound() : Results.Json(store[(int)id - 1], AppJson.Default.Order));
app.MapGet("/orders", (int? limit) => Results.Json(store.Take(Math.Max(0, limit ?? 20)).ToList(), AppJson.Default.ListOrder));
app.MapGet("/hello", () => Results.Json(new Dictionary<string, string> { ["message"] = "Hello, v1" }, AppJson.Default.DictionaryStringString));
app.Run();

record Address(string Street, string City, string Region, string PostalCode, string Country);
record OrderLine(string Sku, string Description, int Quantity, double UnitPrice);
record NewOrder(string Customer, string Email, Address Address, List<OrderLine> Lines);
record Order(long Id, string Customer, string Email, Address Address, List<OrderLine> Lines, double Total);

[JsonSourceGenerationOptions(PropertyNamingPolicy = JsonKnownNamingPolicy.CamelCase)]
[JsonSerializable(typeof(NewOrder))]
[JsonSerializable(typeof(Order))]
[JsonSerializable(typeof(List<Order>))]
[JsonSerializable(typeof(Dictionary<string, string>))]
partial class AppJson : JsonSerializerContext { }
