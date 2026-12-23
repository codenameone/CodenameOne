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

import { Body, Controller, Get, HttpCode, NotFoundException, Param, Post, Query } from '@nestjs/common';
import { IsArray, IsInt, IsNotEmpty, IsNumber, IsString, Min, ValidateNested } from 'class-validator';
import { Type } from 'class-transformer';

class AddressDto {
  @IsString() street: string;
  @IsString() city: string;
  @IsString() region: string;
  @IsString() postalCode: string;
  @IsString() country: string;
}
class OrderLineDto {
  @IsString() @IsNotEmpty() sku: string;
  @IsString() description: string;
  @IsInt() @Min(1) quantity: number;
  @IsNumber() unitPrice: number;
}
class NewOrderDto {
  @IsString() customer: string;
  @IsString() email: string;
  @ValidateNested() @Type(() => AddressDto) address: AddressDto;
  @IsArray() @ValidateNested({ each: true }) @Type(() => OrderLineDto) lines: OrderLineDto[];
}

function total(lines: OrderLineDto[]): number { let t = 0; for (const l of lines) t += l.quantity * l.unitPrice; return t; }

const store: any[] = [];
for (let i = 1; i <= 1000; i++) {
  const lines: OrderLineDto[] = [];
  for (let j = 0; j < 20; j++) {
    lines.push({ sku: 'SKU-WIDGET-' + (i * 20 + j), description: 'Widget number ' + j + ' of order ' + i, quantity: 1 + (j % 5), unitPrice: 9.5 + j });
  }
  store.push({ id: i, customer: 'Customer ' + i, email: 'customer' + i + '@example.com',
    address: { street: '1 Main Street', city: 'Springfield', region: 'IL', postalCode: '62701', country: 'US' }, lines, total: total(lines) });
}
let ids = 1000;

@Controller()
export class OrdersController {
  @Post('orders') @HttpCode(200)
  place(@Body() n: NewOrderDto) {
    return { id: ++ids, customer: n.customer, email: n.email, address: n.address, lines: n.lines, total: total(n.lines) };
  }
  @Get('orders/:id')
  find(@Param('id') id: string) {
    const o = store[Number(id) - 1];
    if (!o) throw new NotFoundException();
    return o;
  }
  @Get('orders')
  list(@Query('limit') limit?: string) {
    let n = limit === undefined ? 20 : parseInt(limit, 10);
    if (Number.isNaN(n)) n = 20;
    return store.slice(0, Math.max(0, n));
  }
  @Get('hello')
  hello() { return { message: 'Hello, v1' }; }
}
