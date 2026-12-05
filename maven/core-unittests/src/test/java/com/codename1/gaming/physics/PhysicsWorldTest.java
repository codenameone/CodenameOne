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
package com.codename1.gaming.physics;

import com.codename1.gaming.Sprite;
import com.codename1.gaming.physics.box2d.collision.shapes.ShapeType;
import com.codename1.gaming.physics.box2d.dynamics.Fixture;
import com.codename1.ui.geom.GeneralPath;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for {@link PhysicsWorld}. These drive the shaded Box2D engine through a
/// few real simulations (gravity, resting on a floor, contacts, sprite syncing), so
/// they exercise a large slice of the physics stack end to end.
class PhysicsWorldTest {

    private static final float DT = 1f / 60f;

    private static void steps(PhysicsWorld w, int n) {
        for (int i = 0; i < n; i++) {
            w.step(DT);
        }
    }

    @Test
    void defaultsAndPixelsPerMeter() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        assertEquals(30f, w.getPixelsPerMeter(), 0.001);
        assertNotNull(w.getNativeWorld());
        w.setPixelsPerMeter(50f);
        assertEquals(50f, w.getPixelsPerMeter(), 0.001);
    }

    @Test
    void dynamicBodyFallsUnderGravity() {
        PhysicsWorld w = new PhysicsWorld(0, 600);   // y+ is down the screen
        PhysicsBody box = w.createBox(100, 100, 20, 20, BodyType.DYNAMIC);
        float startY = box.getY();
        steps(w, 30);
        assertTrue(box.getY() > startY + 5, "box should fall downward; y=" + box.getY());
        assertEquals(100, box.getX(), 2.0, "no horizontal drift expected");
    }

    @Test
    void staticBodyDoesNotMove() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        PhysicsBody floor = w.createBox(160, 400, 320, 40, BodyType.STATIC);
        steps(w, 60);
        assertEquals(400, floor.getY(), 0.001);
        assertEquals(160, floor.getX(), 0.001);
    }

    @Test
    void dynamicBodyRestsOnStaticFloor() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        w.createBox(160, 400, 320, 40, BodyType.STATIC);     // floor, top edge at y=380
        PhysicsBody box = w.createBox(160, 100, 20, 20, BodyType.DYNAMIC);
        steps(w, 300);
        float y = box.getY();
        // it should settle on top of the floor (~370), not pass through it
        assertTrue(y > 350 && y < 390, "box should rest on the floor; y=" + y);
    }

    @Test
    void contactListenerFiresOnCollision() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        w.createBox(160, 400, 320, 40, BodyType.STATIC);
        w.createBox(160, 300, 20, 20, BodyType.DYNAMIC);
        final boolean[] began = {false};
        ContactListener l = new ContactListener() {
            @Override
            public void beginContact(PhysicsContact c) {
                began[0] = true;
                assertNotNull(c.getBodyA());
                assertNotNull(c.getBodyB());
            }
            @Override
            public void endContact(PhysicsContact c) {
            }
        };
        w.addContactListener(l);
        steps(w, 240);
        assertTrue(began[0], "the falling box should have contacted the floor");
        w.removeContactListener(l);
    }

    @Test
    void circleAndPolygonBodies() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        PhysicsBody circle = w.createCircle(100, 100, 15, BodyType.DYNAMIC);
        assertNotNull(circle.getNativeBody());
        PhysicsBody poly = w.createPolygon(200, 100,
                new float[]{0, 0, 20, 0, 10, 20}, BodyType.DYNAMIC);
        assertNotNull(poly.getNativeBody());
        steps(w, 20);
        assertTrue(circle.getY() > 100);   // both fall
        assertTrue(poly.getY() > 100);
    }

    @Test
    void removeBodyStopsItSimulating() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        PhysicsBody a = w.createBox(100, 100, 20, 20, BodyType.DYNAMIC);
        PhysicsBody b = w.createBox(200, 100, 20, 20, BodyType.DYNAMIC);
        w.removeBody(a);
        steps(w, 30);   // must not throw with a removed body
        assertTrue(b.getY() > 100);   // the surviving body still falls
    }

    @Test
    void stepSyncsLinkedSprite() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        PhysicsBody box = w.createBox(100, 100, 20, 20, BodyType.DYNAMIC);
        Sprite sprite = new Sprite();
        box.setLinkedSprite(sprite);
        assertSame(sprite, box.getLinkedSprite());
        steps(w, 30);
        assertTrue(sprite.getY() > 100, "the linked sprite should follow the body down");
        assertEquals(box.getY(), sprite.getY(), 0.5, "sprite tracks the body");
    }

    @Test
    void setGravityRedirectsFall() {
        PhysicsWorld w = new PhysicsWorld(0, 0);
        PhysicsBody box = w.createBox(100, 100, 20, 20, BodyType.DYNAMIC);
        w.setGravity(600, 0);   // gravity to the right, none vertically
        steps(w, 30);
        assertTrue(box.getX() > 105, "box should drift right; x=" + box.getX());
    }

    // ---- createShape: CN1 GeneralPath -> Box2D fixtures ------------------

    private static List<ShapeType> fixtureTypes(PhysicsBody b) {
        List<ShapeType> types = new ArrayList<ShapeType>();
        for (Fixture f = b.getNativeBody().m_fixtureList; f != null; f = f.getNext()) {
            types.add(f.getType());
        }
        return types;
    }

    @Test
    void createShapeConvexClosedPathBecomesPolygon() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        GeneralPath square = new GeneralPath();
        square.moveTo(-10, -10);
        square.lineTo(10, -10);
        square.lineTo(10, 10);
        square.lineTo(-10, 10);
        square.closePath();
        PhysicsBody b = w.createShape(100, 100, square, BodyType.DYNAMIC);
        List<ShapeType> types = fixtureTypes(b);
        assertEquals(1, types.size(), "one closed subpath => one fixture");
        assertEquals(ShapeType.POLYGON, types.get(0), "convex closed path => solid polygon");
    }

    @Test
    void createShapeOpenPathBecomesChain() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        GeneralPath ramp = new GeneralPath();
        ramp.moveTo(-50, 0);
        ramp.lineTo(0, 20);
        ramp.lineTo(50, 0);     // no closePath -> open chain
        PhysicsBody b = w.createShape(0, 300, ramp, BodyType.STATIC);
        List<ShapeType> types = fixtureTypes(b);
        assertEquals(1, types.size());
        assertEquals(ShapeType.CHAIN, types.get(0), "open path => one-sided chain");
    }

    @Test
    void createShapeConcavePathBecomesChain() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        GeneralPath arrow = new GeneralPath();   // a concave chevron
        arrow.moveTo(0, 0);
        arrow.lineTo(10, 5);
        arrow.lineTo(0, 10);
        arrow.lineTo(4, 5);
        arrow.closePath();
        PhysicsBody b = w.createShape(0, 0, arrow, BodyType.STATIC);
        assertEquals(ShapeType.CHAIN, fixtureTypes(b).get(0), "concave closed path => chain, not a wrong convex hull");
    }

    @Test
    void createShapeMultipleSubpathsBecomesCompound() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        GeneralPath two = new GeneralPath();
        two.moveTo(-20, -5);
        two.lineTo(-10, -5);
        two.lineTo(-10, 5);
        two.lineTo(-20, 5);
        two.closePath();
        two.moveTo(10, -5);
        two.lineTo(20, -5);
        two.lineTo(20, 5);
        two.lineTo(10, 5);
        two.closePath();
        PhysicsBody b = w.createShape(0, 0, two, BodyType.DYNAMIC);
        assertEquals(2, fixtureTypes(b).size(), "two subpaths => a compound body with two fixtures");
    }

    @Test
    void createShapeFloorActuallyCollides() {
        // a wide static floor described as a GeneralPath; a dynamic box must rest on it
        PhysicsWorld w = new PhysicsWorld(0, 600);
        GeneralPath slab = new GeneralPath();
        slab.moveTo(-150, -8);
        slab.lineTo(150, -8);
        slab.lineTo(150, 8);
        slab.lineTo(-150, 8);
        slab.closePath();
        w.createShape(100, 300, slab, BodyType.STATIC);
        PhysicsBody box = w.createBox(100, 100, 20, 20, BodyType.DYNAMIC);
        steps(w, 180);
        assertTrue(box.getY() > 150, "box should have fallen from y=100");
        assertTrue(box.getY() < 300, "box must rest on the floor, not pass through; y=" + box.getY());
    }

    @Test
    void setDebugFillAlphaIsSafeBeforeFirstDraw() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        w.setDebugFillAlpha(40);                 // before any debugDraw() -> must not throw
        assertNotNull(w.getDebugDraw());          // renderer created lazily, package-private accessor
    }

    @Test
    void oneWayPlatformHoldsFromAboveAndLetsThroughFromBelow() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        PhysicsBody ledge = w.createBox(160, 300, 200, 10, BodyType.STATIC);
        w.setOneWay(ledge, true);
        PhysicsBody falling = w.createBox(100, 200, 20, 20, BodyType.DYNAMIC);
        PhysicsBody rising = w.createBox(220, 400, 20, 20, BodyType.DYNAMIC);
        rising.setLinearVelocity(0, -900);
        steps(w, 90);
        assertEquals(285, falling.getY(), 2, "landed on top");
        assertTrue(rising.getY() < 285, "jumped up through it");

        w.setOneWay(ledge, false);
        PhysicsBody blocked = w.createBox(160, 400, 20, 20, BodyType.DYNAMIC);
        blocked.setLinearVelocity(0, -900);
        steps(w, 20);
        assertTrue(blocked.getY() > 300, "solid again");
    }

    @Test
    void contactFilterLetsBodiesPassThrough() {
        PhysicsWorld w = new PhysicsWorld(0, 600);
        final PhysicsBody floor = w.createBox(160, 400, 320, 40, BodyType.STATIC);
        PhysicsBody ghost = w.createBox(160, 300, 20, 20, BodyType.DYNAMIC);
        final PhysicsBody[] passer = {ghost};
        w.setContactFilter(new ContactFilter() {
            @Override
            public boolean shouldCollide(PhysicsBody a, PhysicsBody b, float nx, float ny) {
                return a != passer[0] && b != passer[0];
            }
        });
        steps(w, 60);
        assertTrue(ghost.getY() > 420, "fell through the floor");
    }
}
