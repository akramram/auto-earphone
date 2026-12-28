// Transparent stills for the AutoEarphone landing page, composed from the video catalogue.
// Copy to src/web.tsx in a scratch copy of the FacelessStudio video project, then renderStill the ids below as PNG.
import { useThree } from "@react-three/fiber";
import { ThreeCanvas } from "@remotion/three";
import { useLayoutEffect } from "react";
import { registerRoot, Still } from "remotion";
import type { PerspectiveCamera } from "three";
import type { Vec3 } from "./characters/base-rig";
import { Character } from "./characters/build-character";
import { PropModel } from "./props/build-prop";
import { Lights } from "./render/three-scene";

type P = { id: string; at: Vec3; ry?: number; s?: number; screen?: string };
type Shot = { w: number; h: number; pos: Vec3; target: Vec3; pose: string; who: Vec3; turn: number; props: P[] };

const car: P = { id: "prop_mobil", at: [0.95, 0, -1.5], ry: -42, s: 0.8 };
const shots: Record<string, Shot> = {
  hero: {
    w: 1200, h: 1100, pos: [0, 1.75, 8.2], target: [-0.1, 0.99, 0], pose: "pose_menjelaskan", who: [0.3, 0, -0.05], turn: -6,
    props: [
      { id: "prop_ponsel", at: [-0.58, 0.63, 0.28], ry: 8, s: 1.2, screen: "screen_app_nyala" },
      { id: "prop_nada", at: [0.82, 1.62, 0.1], s: 0.95 },
      { id: "prop_nada", at: [-0.2, 1.78, -0.2], s: 0.7 },
    ],
  },
  mobil: {
    w: 1200, h: 940, pos: [0.1, 2.0, 9.3], target: [0.25, 0.98, -0.3], pose: "pose_bingung", who: [-0.55, 0, 0.3], turn: 18,
    props: [car, { id: "prop_gelombang", at: [1.05, 1.34, -1.2] }, { id: "prop_nada", at: [0.3, 1.55, -0.6], s: 1.1 }, { id: "prop_nada", at: [0.62, 1.18, -0.6], s: 0.8 }],
  },
  earphone: {
    w: 1200, h: 940, pos: [0.1, 2.0, 9.3], target: [0.25, 0.98, -0.3], pose: "pose_mengangkat", who: [-0.55, 0, 0.3], turn: 14,
    props: [car, { id: "prop_nada", at: [0.05, 1.62, 0.35], s: 0.95 }, { id: "prop_nada", at: [-1.14, 1.5, 0.35], s: 0.8 }],
  },
  dadah: { w: 700, h: 940, pos: [0, 1.75, 8.2], target: [0, 0.98, 0], pose: "pose_melambai", who: [0, 0, 0], turn: -8, props: [] },
};

const Rig = ({ pos, target }: { pos: Vec3; target: Vec3 }) => {
  const camera = useThree((s) => s.camera) as PerspectiveCamera;
  useLayoutEffect(() => {
    camera.position.set(...pos);
    camera.fov = 16;
    camera.lookAt(...target);
    camera.updateProjectionMatrix();
  });
  return null;
};

const View = ({ id }: { id: string }) => {
  const s = shots[id]!;
  return (
    <ThreeCanvas width={s.w} height={s.h} flat shadows="percentage" camera={{ fov: 16, near: 0.1, far: 90 }}>
      <Rig pos={s.pos} target={s.target} />
      <Lights lightingId="lighting_siang" />
      <Character frame={0} spec={{ characterId: "tokoh_utama", outfitId: "outfit_hoodie_periwinkle", poseId: s.pose, position: s.who, rotationY: s.turn, wearPropIds: ["prop_earbuds"] }} />
      {s.props.map((p, i) => (
        <group key={i} position={p.at} rotation={[0, ((p.ry ?? 0) * Math.PI) / 180, 0]} scale={p.s ?? 1}>
          <PropModel propId={p.id} frame={0} screenId={p.screen} screenIds={p.screen ? [p.screen] : []} />
        </group>
      ))}
    </ThreeCanvas>
  );
};

registerRoot(() => (
  <>{Object.entries(shots).map(([id, s]) => <Still key={id} id={id} component={View} defaultProps={{ id }} width={s.w} height={s.h} />)}</>
));
