# Create API source audit

Reviewed Create 6.0.10 source for Minecraft 1.21.1 at commit
`ac0c444d9828da3453ae8cc65338e8de063286fb`.

The implementation uses the following expected public API surfaces:
- `AbstractContraptionEntity`: base entity type and `collidingEntities` surface-contact map.
- `ContraptionCollider`: registers entities after surface collision resolution.
- `ControlledContraptionEntity`: interpolated `getAngle(float)` and `getRotationAxis()`.
- `BearingContraption` and `ClockworkContraption`: identify supported bearing types.
- `OrientedContraptionEntity`: `getViewYRot(float)`.
- `CarriageContraptionEntity`: train carriage type, checked before its oriented superclass.
- `ContraptionPlayerPassengerRotation`: Create's built-in seated-camera yaw handling.

Upstream source:
- https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/contraptions/actors/seat/ContraptionPlayerPassengerRotation.java
- https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/contraptions/AbstractContraptionEntity.java
- https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/contraptions/ContraptionCollider.java
- https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/contraptions/ControlledContraptionEntity.java

Create is not a compile-time dependency. Its classes are loaded reflectively only after NeoForge reports mod ID `create` as loaded. A real build and in-game compatibility test are still required.
