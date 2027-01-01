package com.pylotlight.actwire

fun main() {
    val bounds = ControlBounds(20, 30, 180, 90)
    val policy = SemanticTapPolicy
    check(policy.permitted(true,true,true,true,bounds,bounds,true,false))
    check(!policy.permitted(false,true,true,true,bounds,bounds,true,false)) // accepted/unknown ACTION_CLICK
    check(!policy.permitted(true,false,true,true,bounds,bounds,true,false)) // screen changed
    check(!policy.permitted(true,true,false,true,bounds,bounds,true,false)) // generic unknown role
    check(!policy.permitted(true,true,true,false,bounds,bounds,true,false)) // node reclassified
    check(!policy.permitted(true,true,true,true,bounds,bounds.copy(left=21),true,false))
    check(!policy.permitted(true,true,true,true,bounds,bounds,false,false)) // covered point
    check(!policy.permitted(true,true,true,true,bounds,bounds,true,true)) // competing overlapping control
    check(!policy.permitted(true,true,true,true,null,bounds,true,false))
    check(policy.contains(bounds,100,60))
    check(!policy.contains(bounds,180,90))
    println("Explicit rejection, verified semantic role, fresh geometry, occlusion and no-retry fallback tests passed")
}
