
/* =====================================================================
   COMPUTE WORKER  (runs from a Blob, so the UI never freezes)
   Sections:  [A] splat sampler   [B] density field   [C] marching cubes
              [D] mesh cleaning   [E] UV unwrap       [F] baker
              [G] quad conversion
   ===================================================================== */
'use strict';
const EDGE_TABLE = [0x0,0x109,0x203,0x30a,0x406,0x50f,0x605,0x70c,0x80c,0x905,0xa0f,0xb06,0xc0a,0xd03,0xe09,0xf00,0x190,0x99,0x393,0x29a,0x596,0x49f,0x795,0x69c,0x99c,0x895,0xb9f,0xa96,0xd9a,0xc93,0xf99,0xe90,0x230,0x339,0x33,0x13a,0x636,0x73f,0x435,0x53c,0xa3c,0xb35,0x83f,0x936,0xe3a,0xf33,0xc39,0xd30,0x3a0,0x2a9,0x1a3,0xaa,0x7a6,0x6af,0x5a5,0x4ac,0xbac,0xaa5,0x9af,0x8a6,0xfaa,0xea3,0xda9,0xca0,0x460,0x569,0x663,0x76a,0x66,0x16f,0x265,0x36c,0xc6c,0xd65,0xe6f,0xf66,0x86a,0x963,0xa69,0xb60,0x5f0,0x4f9,0x7f3,0x6fa,0x1f6,0xff,0x3f5,0x2fc,0xdfc,0xcf5,0xfff,0xef6,0x9fa,0x8f3,0xbf9,0xaf0,0x650,0x759,0x453,0x55a,0x256,0x35f,0x55,0x15c,0xe5c,0xf55,0xc5f,0xd56,0xa5a,0xb53,0x859,0x950,0x7c0,0x6c9,0x5c3,0x4ca,0x3c6,0x2cf,0x1c5,0xcc,0xfcc,0xec5,0xdcf,0xcc6,0xbca,0xac3,0x9c9,0x8c0,0x8c0,0x9c9,0xac3,0xbca,0xcc6,0xdcf,0xec5,0xfcc,0xcc,0x1c5,0x2cf,0x3c6,0x4ca,0x5c3,0x6c9,0x7c0,0x950,0x859,0xb53,0xa5a,0xd56,0xc5f,0xf55,0xe5c,0x15c,0x55,0x35f,0x256,0x55a,0x453,0x759,0x650,0xaf0,0xbf9,0x8f3,0x9fa,0xef6,0xfff,0xcf5,0xdfc,0x2fc,0x3f5,0xff,0x1f6,0x6fa,0x7f3,0x4f9,0x5f0,0xb60,0xa69,0x963,0x86a,0xf66,0xe6f,0xd65,0xc6c,0x36c,0x265,0x16f,0x66,0x76a,0x663,0x569,0x460,0xca0,0xda9,0xea3,0xfaa,0x8a6,0x9af,0xaa5,0xbac,0x4ac,0x5a5,0x6af,0x7a6,0xaa,0x1a3,0x2a9,0x3a0,0xd30,0xc39,0xf33,0xe3a,0x936,0x83f,0xb35,0xa3c,0x53c,0x435,0x73f,0x636,0x13a,0x33,0x339,0x230,0xe90,0xf99,0xc93,0xd9a,0xa96,0xb9f,0x895,0x99c,0x69c,0x795,0x49f,0x596,0x29a,0x393,0x99,0x190,0xf00,0xe09,0xd03,0xc0a,0xb06,0xa0f,0x905,0x80c,0x70c,0x605,0x50f,0x406,0x30a,0x203,0x109,0x0];
const TRI_TABLE = [-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,8,3,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,1,9,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,1,8,3,9,8,1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,1,2,10,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,8,3,1,2,10,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,9,2,10,0,2,9,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,2,8,3,2,10,8,10,9,8,-1,-1,-1,-1,-1,-1,-1,3,11,2,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,11,2,8,11,0,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,1,9,0,2,3,11,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,1,11,2,1,9,11,9,8,11,-1,-1,-1,-1,-1,-1,-1,3,10,1,11,10,3,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,10,1,0,8,10,8,11,10,-1,-1,-1,-1,-1,-1,-1,3,9,0,3,11,9,11,10,9,-1,-1,-1,-1,-1,-1,-1,9,8,10,10,8,11,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,4,7,8,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,4,3,0,7,3,4,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,1,9,8,4,7,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,4,1,9,4,7,1,7,3,1,-1,-1,-1,-1,-1,-1,-1,1,2,10,8,4,7,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,3,4,7,3,0,4,1,2,10,-1,-1,-1,-1,-1,-1,-1,9,2,10,9,0,2,8,4,7,-1,-1,-1,-1,-1,-1,-1,2,10,9,2,9,7,2,7,3,7,9,4,-1,-1,-1,-1,8,4,7,3,11,2,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,11,4,7,11,2,4,2,0,4,-1,-1,-1,-1,-1,-1,-1,9,0,1,8,4,7,2,3,11,-1,-1,-1,-1,-1,-1,-1,4,7,11,9,4,11,9,11,2,9,2,1,-1,-1,-1,-1,3,10,1,3,11,10,7,8,4,-1,-1,-1,-1,-1,-1,-1,1,11,10,1,4,11,1,0,4,7,11,4,-1,-1,-1,-1,4,7,8,9,0,11,9,11,10,11,0,3,-1,-1,-1,-1,4,7,11,4,11,9,9,11,10,-1,-1,-1,-1,-1,-1,-1,9,5,4,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,9,5,4,0,8,3,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,5,4,1,5,0,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,8,5,4,8,3,5,3,1,5,-1,-1,-1,-1,-1,-1,-1,1,2,10,9,5,4,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,3,0,8,1,2,10,4,9,5,-1,-1,-1,-1,-1,-1,-1,5,2,10,5,4,2,4,0,2,-1,-1,-1,-1,-1,-1,-1,2,10,5,3,2,5,3,5,4,3,4,8,-1,-1,-1,-1,9,5,4,2,3,11,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,11,2,0,8,11,4,9,5,-1,-1,-1,-1,-1,-1,-1,0,5,4,0,1,5,2,3,11,-1,-1,-1,-1,-1,-1,-1,2,1,5,2,5,8,2,8,11,4,8,5,-1,-1,-1,-1,10,3,11,10,1,3,9,5,4,-1,-1,-1,-1,-1,-1,-1,4,9,5,0,8,1,8,10,1,8,11,10,-1,-1,-1,-1,5,4,0,5,0,11,5,11,10,11,0,3,-1,-1,-1,-1,5,4,8,5,8,10,10,8,11,-1,-1,-1,-1,-1,-1,-1,9,7,8,5,7,9,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,9,3,0,9,5,3,5,7,3,-1,-1,-1,-1,-1,-1,-1,0,7,8,0,1,7,1,5,7,-1,-1,-1,-1,-1,-1,-1,1,5,3,3,5,7,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,9,7,8,9,5,7,10,1,2,-1,-1,-1,-1,-1,-1,-1,10,1,2,9,5,0,5,3,0,5,7,3,-1,-1,-1,-1,8,0,2,8,2,5,8,5,7,10,5,2,-1,-1,-1,-1,2,10,5,2,5,3,3,5,7,-1,-1,-1,-1,-1,-1,-1,7,9,5,7,8,9,3,11,2,-1,-1,-1,-1,-1,-1,-1,9,5,7,9,7,2,9,2,0,2,7,11,-1,-1,-1,-1,2,3,11,0,1,8,1,7,8,1,5,7,-1,-1,-1,-1,11,2,1,11,1,7,7,1,5,-1,-1,-1,-1,-1,-1,-1,9,5,8,8,5,7,10,1,3,10,3,11,-1,-1,-1,-1,5,7,0,5,0,9,7,11,0,1,0,10,11,10,0,-1,11,10,0,11,0,3,10,5,0,8,0,7,5,7,0,-1,11,10,5,7,11,5,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,10,6,5,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,8,3,5,10,6,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,9,0,1,5,10,6,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,1,8,3,1,9,8,5,10,6,-1,-1,-1,-1,-1,-1,-1,1,6,5,2,6,1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,1,6,5,1,2,6,3,0,8,-1,-1,-1,-1,-1,-1,-1,9,6,5,9,0,6,0,2,6,-1,-1,-1,-1,-1,-1,-1,5,9,8,5,8,2,5,2,6,3,2,8,-1,-1,-1,-1,2,3,11,10,6,5,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,11,0,8,11,2,0,10,6,5,-1,-1,-1,-1,-1,-1,-1,0,1,9,2,3,11,5,10,6,-1,-1,-1,-1,-1,-1,-1,5,10,6,1,9,2,9,11,2,9,8,11,-1,-1,-1,-1,6,3,11,6,5,3,5,1,3,-1,-1,-1,-1,-1,-1,-1,0,8,11,0,11,5,0,5,1,5,11,6,-1,-1,-1,-1,3,11,6,0,3,6,0,6,5,0,5,9,-1,-1,-1,-1,6,5,9,6,9,11,11,9,8,-1,-1,-1,-1,-1,-1,-1,5,10,6,4,7,8,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,4,3,0,4,7,3,6,5,10,-1,-1,-1,-1,-1,-1,-1,1,9,0,5,10,6,8,4,7,-1,-1,-1,-1,-1,-1,-1,10,6,5,1,9,7,1,7,3,7,9,4,-1,-1,-1,-1,6,1,2,6,5,1,4,7,8,-1,-1,-1,-1,-1,-1,-1,1,2,5,5,2,6,3,0,4,3,4,7,-1,-1,-1,-1,8,4,7,9,0,5,0,6,5,0,2,6,-1,-1,-1,-1,7,3,9,7,9,4,3,2,9,5,9,6,2,6,9,-1,3,11,2,7,8,4,10,6,5,-1,-1,-1,-1,-1,-1,-1,5,10,6,4,7,2,4,2,0,2,7,11,-1,-1,-1,-1,0,1,9,4,7,8,2,3,11,5,10,6,-1,-1,-1,-1,9,2,1,9,11,2,9,4,11,7,11,4,5,10,6,-1,8,4,7,3,11,5,3,5,1,5,11,6,-1,-1,-1,-1,5,1,11,5,11,6,1,0,11,7,11,4,0,4,11,-1,0,5,9,0,6,5,0,3,6,11,6,3,8,4,7,-1,6,5,9,6,9,11,4,7,9,7,11,9,-1,-1,-1,-1,10,4,9,6,4,10,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,4,10,6,4,9,10,0,8,3,-1,-1,-1,-1,-1,-1,-1,10,0,1,10,6,0,6,4,0,-1,-1,-1,-1,-1,-1,-1,8,3,1,8,1,6,8,6,4,6,1,10,-1,-1,-1,-1,1,4,9,1,2,4,2,6,4,-1,-1,-1,-1,-1,-1,-1,3,0,8,1,2,9,2,4,9,2,6,4,-1,-1,-1,-1,0,2,4,4,2,6,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,8,3,2,8,2,4,4,2,6,-1,-1,-1,-1,-1,-1,-1,10,4,9,10,6,4,11,2,3,-1,-1,-1,-1,-1,-1,-1,0,8,2,2,8,11,4,9,10,4,10,6,-1,-1,-1,-1,3,11,2,0,1,6,0,6,4,6,1,10,-1,-1,-1,-1,6,4,1,6,1,10,4,8,1,2,1,11,8,11,1,-1,9,6,4,9,3,6,9,1,3,11,6,3,-1,-1,-1,-1,8,11,1,8,1,0,11,6,1,9,1,4,6,4,1,-1,3,11,6,3,6,0,0,6,4,-1,-1,-1,-1,-1,-1,-1,6,4,8,11,6,8,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,7,10,6,7,8,10,8,9,10,-1,-1,-1,-1,-1,-1,-1,0,7,3,0,10,7,0,9,10,6,7,10,-1,-1,-1,-1,10,6,7,1,10,7,1,7,8,1,8,0,-1,-1,-1,-1,10,6,7,10,7,1,1,7,3,-1,-1,-1,-1,-1,-1,-1,1,2,6,1,6,8,1,8,9,8,6,7,-1,-1,-1,-1,2,6,9,2,9,1,6,7,9,0,9,3,7,3,9,-1,7,8,0,7,0,6,6,0,2,-1,-1,-1,-1,-1,-1,-1,7,3,2,6,7,2,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,2,3,11,10,6,8,10,8,9,8,6,7,-1,-1,-1,-1,2,0,7,2,7,11,0,9,7,6,7,10,9,10,7,-1,1,8,0,1,7,8,1,10,7,6,7,10,2,3,11,-1,11,2,1,11,1,7,10,6,1,6,7,1,-1,-1,-1,-1,8,9,6,8,6,7,9,1,6,11,6,3,1,3,6,-1,0,9,1,11,6,7,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,7,8,0,7,0,6,3,11,0,11,6,0,-1,-1,-1,-1,7,11,6,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,7,6,11,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,3,0,8,11,7,6,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,1,9,11,7,6,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,8,1,9,8,3,1,11,7,6,-1,-1,-1,-1,-1,-1,-1,10,1,2,6,11,7,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,1,2,10,3,0,8,6,11,7,-1,-1,-1,-1,-1,-1,-1,2,9,0,2,10,9,6,11,7,-1,-1,-1,-1,-1,-1,-1,6,11,7,2,10,3,10,8,3,10,9,8,-1,-1,-1,-1,7,2,3,6,2,7,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,7,0,8,7,6,0,6,2,0,-1,-1,-1,-1,-1,-1,-1,2,7,6,2,3,7,0,1,9,-1,-1,-1,-1,-1,-1,-1,1,6,2,1,8,6,1,9,8,8,7,6,-1,-1,-1,-1,10,7,6,10,1,7,1,3,7,-1,-1,-1,-1,-1,-1,-1,10,7,6,1,7,10,1,8,7,1,0,8,-1,-1,-1,-1,0,3,7,0,7,10,0,10,9,6,10,7,-1,-1,-1,-1,7,6,10,7,10,8,8,10,9,-1,-1,-1,-1,-1,-1,-1,6,8,4,11,8,6,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,3,6,11,3,0,6,0,4,6,-1,-1,-1,-1,-1,-1,-1,8,6,11,8,4,6,9,0,1,-1,-1,-1,-1,-1,-1,-1,9,4,6,9,6,3,9,3,1,11,3,6,-1,-1,-1,-1,6,8,4,6,11,8,2,10,1,-1,-1,-1,-1,-1,-1,-1,1,2,10,3,0,11,0,6,11,0,4,6,-1,-1,-1,-1,4,11,8,4,6,11,0,2,9,2,10,9,-1,-1,-1,-1,10,9,3,10,3,2,9,4,3,11,3,6,4,6,3,-1,8,2,3,8,4,2,4,6,2,-1,-1,-1,-1,-1,-1,-1,0,4,2,4,6,2,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,1,9,0,2,3,4,2,4,6,4,3,8,-1,-1,-1,-1,1,9,4,1,4,2,2,4,6,-1,-1,-1,-1,-1,-1,-1,8,1,3,8,6,1,8,4,6,6,10,1,-1,-1,-1,-1,10,1,0,10,0,6,6,0,4,-1,-1,-1,-1,-1,-1,-1,4,6,3,4,3,8,6,10,3,0,3,9,10,9,3,-1,10,9,4,6,10,4,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,4,9,5,7,6,11,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,8,3,4,9,5,11,7,6,-1,-1,-1,-1,-1,-1,-1,5,0,1,5,4,0,7,6,11,-1,-1,-1,-1,-1,-1,-1,11,7,6,8,3,4,3,5,4,3,1,5,-1,-1,-1,-1,9,5,4,10,1,2,7,6,11,-1,-1,-1,-1,-1,-1,-1,6,11,7,1,2,10,0,8,3,4,9,5,-1,-1,-1,-1,7,6,11,5,4,10,4,2,10,4,0,2,-1,-1,-1,-1,3,4,8,3,5,4,3,2,5,10,5,2,11,7,6,-1,7,2,3,7,6,2,5,4,9,-1,-1,-1,-1,-1,-1,-1,9,5,4,0,8,6,0,6,2,6,8,7,-1,-1,-1,-1,3,6,2,3,7,6,1,5,0,5,4,0,-1,-1,-1,-1,6,2,8,6,8,7,2,1,8,4,8,5,1,5,8,-1,9,5,4,10,1,6,1,7,6,1,3,7,-1,-1,-1,-1,1,6,10,1,7,6,1,0,7,8,7,0,9,5,4,-1,4,0,10,4,10,5,0,3,10,6,10,7,3,7,10,-1,7,6,10,7,10,8,5,4,10,4,8,10,-1,-1,-1,-1,6,9,5,6,11,9,11,8,9,-1,-1,-1,-1,-1,-1,-1,3,6,11,0,6,3,0,5,6,0,9,5,-1,-1,-1,-1,0,11,8,0,5,11,0,1,5,5,6,11,-1,-1,-1,-1,6,11,3,6,3,5,5,3,1,-1,-1,-1,-1,-1,-1,-1,1,2,10,9,5,11,9,11,8,11,5,6,-1,-1,-1,-1,0,11,3,0,6,11,0,9,6,5,6,9,1,2,10,-1,11,8,5,11,5,6,8,0,5,10,5,2,0,2,5,-1,6,11,3,6,3,5,2,10,3,10,5,3,-1,-1,-1,-1,5,8,9,5,2,8,5,6,2,3,8,2,-1,-1,-1,-1,9,5,6,9,6,0,0,6,2,-1,-1,-1,-1,-1,-1,-1,1,5,8,1,8,0,5,6,8,3,8,2,6,2,8,-1,1,5,6,2,1,6,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,1,3,6,1,6,10,3,8,6,5,6,9,8,9,6,-1,10,1,0,10,0,6,9,5,0,5,6,0,-1,-1,-1,-1,0,3,8,5,6,10,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,10,5,6,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,11,5,10,7,5,11,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,11,5,10,11,7,5,8,3,0,-1,-1,-1,-1,-1,-1,-1,5,11,7,5,10,11,1,9,0,-1,-1,-1,-1,-1,-1,-1,10,7,5,10,11,7,9,8,1,8,3,1,-1,-1,-1,-1,11,1,2,11,7,1,7,5,1,-1,-1,-1,-1,-1,-1,-1,0,8,3,1,2,7,1,7,5,7,2,11,-1,-1,-1,-1,9,7,5,9,2,7,9,0,2,2,11,7,-1,-1,-1,-1,7,5,2,7,2,11,5,9,2,3,2,8,9,8,2,-1,2,5,10,2,3,5,3,7,5,-1,-1,-1,-1,-1,-1,-1,8,2,0,8,5,2,8,7,5,10,2,5,-1,-1,-1,-1,9,0,1,5,10,3,5,3,7,3,10,2,-1,-1,-1,-1,9,8,2,9,2,1,8,7,2,10,2,5,7,5,2,-1,1,3,5,3,7,5,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,8,7,0,7,1,1,7,5,-1,-1,-1,-1,-1,-1,-1,9,0,3,9,3,5,5,3,7,-1,-1,-1,-1,-1,-1,-1,9,8,7,5,9,7,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,5,8,4,5,10,8,10,11,8,-1,-1,-1,-1,-1,-1,-1,5,0,4,5,11,0,5,10,11,11,3,0,-1,-1,-1,-1,0,1,9,8,4,10,8,10,11,10,4,5,-1,-1,-1,-1,10,11,4,10,4,5,11,3,4,9,4,1,3,1,4,-1,2,5,1,2,8,5,2,11,8,4,5,8,-1,-1,-1,-1,0,4,11,0,11,3,4,5,11,2,11,1,5,1,11,-1,0,2,5,0,5,9,2,11,5,4,5,8,11,8,5,-1,9,4,5,2,11,3,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,2,5,10,3,5,2,3,4,5,3,8,4,-1,-1,-1,-1,5,10,2,5,2,4,4,2,0,-1,-1,-1,-1,-1,-1,-1,3,10,2,3,5,10,3,8,5,4,5,8,0,1,9,-1,5,10,2,5,2,4,1,9,2,9,4,2,-1,-1,-1,-1,8,4,5,8,5,3,3,5,1,-1,-1,-1,-1,-1,-1,-1,0,4,5,1,0,5,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,8,4,5,8,5,3,9,0,5,0,3,5,-1,-1,-1,-1,9,4,5,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,4,11,7,4,9,11,9,10,11,-1,-1,-1,-1,-1,-1,-1,0,8,3,4,9,7,9,11,7,9,10,11,-1,-1,-1,-1,1,10,11,1,11,4,1,4,0,7,4,11,-1,-1,-1,-1,3,1,4,3,4,8,1,10,4,7,4,11,10,11,4,-1,4,11,7,9,11,4,9,2,11,9,1,2,-1,-1,-1,-1,9,7,4,9,11,7,9,1,11,2,11,1,0,8,3,-1,11,7,4,11,4,2,2,4,0,-1,-1,-1,-1,-1,-1,-1,11,7,4,11,4,2,8,3,4,3,2,4,-1,-1,-1,-1,2,9,10,2,7,9,2,3,7,7,4,9,-1,-1,-1,-1,9,10,7,9,7,4,10,2,7,8,7,0,2,0,7,-1,3,7,10,3,10,2,7,4,10,1,10,0,4,0,10,-1,1,10,2,8,7,4,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,4,9,1,4,1,7,7,1,3,-1,-1,-1,-1,-1,-1,-1,4,9,1,4,1,7,0,8,1,8,7,1,-1,-1,-1,-1,4,0,3,7,4,3,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,4,8,7,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,9,10,8,10,11,8,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,3,0,9,3,9,11,11,9,10,-1,-1,-1,-1,-1,-1,-1,0,1,10,0,10,8,8,10,11,-1,-1,-1,-1,-1,-1,-1,3,1,10,11,3,10,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,1,2,11,1,11,9,9,11,8,-1,-1,-1,-1,-1,-1,-1,3,0,9,3,9,11,1,2,9,2,11,9,-1,-1,-1,-1,0,2,11,8,0,11,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,3,2,11,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,2,3,8,2,8,10,10,8,9,-1,-1,-1,-1,-1,-1,-1,9,10,2,0,9,2,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,2,3,8,2,8,10,0,1,8,1,10,8,-1,-1,-1,-1,1,10,2,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,1,3,8,9,1,8,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,9,1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,0,3,8,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1];

let SPL = null;      // {n,pos,quat,scale,alpha,color}
let SAMPLER = null;  // spatial hash built for the current splats
let VOXEL = 0;

const progress = (text, p) => postMessage({ type: 'progress', text, p });

/* ---------------- [A] SPLAT SAMPLER (spatial hash grid) ---------------- */
function rotationMatrix(q, i) {
  const w = q[i * 4], x = q[i * 4 + 1], y = q[i * 4 + 2], z = q[i * 4 + 3];
  return [1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y),
          2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x),
          2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y)];
}

function buildSampler(S, voxel) {
  const n = S.n, tau = voxel * 0.3;
  const inv = new Float32Array(n * 6);      // inverse covariance
  const reach = new Float32Array(n);
  for (let i = 0; i < n; i++) {
    const R = rotationMatrix(S.quat, i);
    let m00 = 0, m01 = 0, m02 = 0, m11 = 0, m12 = 0, m22 = 0, smax = 0;
    for (let k = 0; k < 3; k++) {
      const s = Math.min(Math.max(S.scale[i * 3 + k], tau), voxel * 5);
      smax = Math.max(smax, s);
      const w = 1 / (s * s), a = R[k], b = R[3 + k], c = R[6 + k];
      m00 += a * a * w; m01 += a * b * w; m02 += a * c * w; m11 += b * b * w; m12 += b * c * w; m22 += c * c * w;
    }
    inv.set([m00, m01, m02, m11, m12, m22], i * 6);
    reach[i] = Math.min(smax * 2, voxel * 4);
  }
  const min = [Infinity, Infinity, Infinity], max = [-Infinity, -Infinity, -Infinity];
  for (let i = 0; i < n; i++) for (let k = 0; k < 3; k++) {
    const v = S.pos[i * 3 + k]; if (v < min[k]) min[k] = v; if (v > max[k]) max[k] = v;
  }
  let cell = voxel * 2.5;
  let dim;
  for (;;) {
    dim = [0, 1, 2].map(k => Math.floor((max[k] - min[k]) / cell) + 1);
    if (dim[0] * dim[1] * dim[2] <= 6e6) break;
    cell *= 1.25;
  }
  const count = new Int32Array(dim[0] * dim[1] * dim[2] + 1);
  const visit = (i, fn) => {
    const r = reach[i];
    const lo = [0, 1, 2].map(k => Math.max(0, Math.floor((S.pos[i * 3 + k] - r - min[k]) / cell)));
    const hi = [0, 1, 2].map(k => Math.min(dim[k] - 1, Math.floor((S.pos[i * 3 + k] + r - min[k]) / cell)));
    for (let z = lo[2]; z <= hi[2]; z++) for (let y = lo[1]; y <= hi[1]; y++) for (let x = lo[0]; x <= hi[0]; x++) fn(x + dim[0] * (y + dim[1] * z));
  };
  for (let i = 0; i < n; i++) visit(i, c => count[c + 1]++);
  for (let c = 1; c < count.length; c++) count[c] += count[c - 1];
  const items = new Int32Array(count[count.length - 1]);
  const fill = count.slice(0, count.length - 1);
  for (let i = 0; i < n; i++) visit(i, c => items[fill[c]++] = i);
  return { S, inv, min, cell, dim, start: count, items, voxel };
}

/* Colour at surface point p with normal nrm. Anisotropic Gaussian weights in
   log space, so the closest splats win even when p is slightly off them. */
const SCRATCH = { id: new Int32Array(4096), lw: new Float64Array(4096) };
function sampleColor(A, px, py, pz, nx, ny, nz, out) {
  const { S, inv, min, cell, dim, start, items, voxel } = A;
  let cx = Math.floor((px - min[0]) / cell), cy = Math.floor((py - min[1]) / cell), cz = Math.floor((pz - min[2]) / cell);
  cx = Math.min(Math.max(cx, 0), dim[0] - 1); cy = Math.min(Math.max(cy, 0), dim[1] - 1); cz = Math.min(Math.max(cz, 0), dim[2] - 1);
  let count = 0, best = -Infinity;
  const pos = S.pos, nd = 1 / (voxel * voxel * 1.6);
  const scan = c => {
    for (let k = start[c]; k < start[c + 1] && count < 4096; k++) {
      const i = items[k], o = i * 6;
      const dx = px - pos[i * 3], dy = py - pos[i * 3 + 1], dz = pz - pos[i * 3 + 2];
      const m = inv[o] * dx * dx + inv[o + 3] * dy * dy + inv[o + 5] * dz * dz + 2 * (inv[o + 1] * dx * dy + inv[o + 2] * dx * dz + inv[o + 4] * dy * dz);
      const h = dx * nx + dy * ny + dz * nz;
      const lw = Math.log(S.alpha[i] + 1e-4) - 0.5 * m - h * h * nd;
      SCRATCH.id[count] = i; SCRATCH.lw[count] = lw; count++;
      if (lw > best) best = lw;
    }
  };
  scan(cx + dim[0] * (cy + dim[1] * cz));
  for (let r = 1; !count && r <= 6; r++)
    for (let z = Math.max(0, cz - r); z <= Math.min(dim[2] - 1, cz + r); z++)
      for (let y = Math.max(0, cy - r); y <= Math.min(dim[1] - 1, cy + r); y++)
        for (let x = Math.max(0, cx - r); x <= Math.min(dim[0] - 1, cx + r); x++)
          if (Math.max(Math.abs(x - cx), Math.abs(y - cy), Math.abs(z - cz)) === r) scan(x + dim[0] * (y + dim[1] * z));
  let r = 0, g = 0, b = 0, sum = 0;
  for (let k = 0; k < count; k++) {
    const d = SCRATCH.lw[k] - best; if (d < -7) continue;
    const w = Math.exp(d), i = SCRATCH.id[k];
    r += S.color[i * 3] * w; g += S.color[i * 3 + 1] * w; b += S.color[i * 3 + 2] * w; sum += w;
  }
  if (!sum) { r = g = b = 0.5; sum = 1; }
  out[0] = r / sum; out[1] = g / sum; out[2] = b / sum;
}

/* signed distance from p along n to where the splats actually are */
function surfaceOffset(A, px, py, pz, nx, ny, nz) {
  const { S, min, cell, dim, start, items, voxel } = A;
  const cx = Math.floor((px - min[0]) / cell), cy = Math.floor((py - min[1]) / cell), cz = Math.floor((pz - min[2]) / cell);
  if (cx < 0 || cy < 0 || cz < 0 || cx >= dim[0] || cy >= dim[1] || cz >= dim[2]) return 0;
  const c = cx + dim[0] * (cy + dim[1] * cz);
  let sum = 0, acc = 0;
  for (let k = start[c]; k < start[c + 1]; k++) {
    const i = items[k];
    const dx = S.pos[i * 3] - px, dy = S.pos[i * 3 + 1] - py, dz = S.pos[i * 3 + 2] - pz;
    const h = dx * nx + dy * ny + dz * nz, t2 = dx * dx + dy * dy + dz * dz - h * h;
    const w = S.alpha[i] * Math.exp(-t2 / (voxel * voxel) - h * h / (voxel * voxel * 9));
    sum += w * h; acc += w;
  }
  return acc > 1e-9 ? Math.max(-3 * voxel, Math.min(voxel, sum / acc)) : 0;
}

/* ---------------- [B] DENSITY FIELD ---------------- */
function autoSettings(S) {
  const n = S.n;
  // robust extent so a few far floaters do not ruin the resolution
  const lo = [], hi = [];
  for (let k = 0; k < 3; k++) {
    const step = Math.max(1, Math.floor(n / 20000)), a = [];
    for (let i = 0; i < n; i += step) a.push(S.pos[i * 3 + k]);
    a.sort((x, y) => x - y);
    const l = a[Math.floor(a.length * 0.002)], h = a[Math.ceil(a.length * 0.998) - 1];
    const pad = (h - l) * 0.04;
    lo.push(l - pad); hi.push(h + pad);
  }
  const L = Math.max(hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]) || 1;
  const spacing = 2 * L / Math.sqrt(n);
  let voxel = Math.max(L / 256, Math.min(L / 80, spacing * 1.1));
  while ((hi[0] - lo[0]) / voxel * (hi[1] - lo[1]) / voxel * (hi[2] - lo[2]) / voxel > 1.3e7) voxel *= 1.08;
  const target = Math.round(Math.max(24000, Math.min(110000, n * 0.45)));
  return { lo, hi, voxel, target };
}

async function buildDensity(S, auto) {
  const { lo, hi, voxel } = auto, pad = 5;
  const dim = [0, 1, 2].map(k => Math.ceil((hi[k] - lo[k]) / voxel) + 2 * pad + 1);
  const origin = lo.map(v => v - pad * voxel);
  const [nx, ny, nz] = dim;
  const field = new Float32Array(nx * ny * nz);
  for (let i = 0; i < S.n; i++) {
    if (i % 20000 === 0) progress('Building density field', i / S.n * 0.35);
    const a = S.alpha[i];
    if (a < 0.08) continue;
    const R = rotationMatrix(S.quat, i);
    let m00 = 0, m01 = 0, m02 = 0, m11 = 0, m12 = 0, m22 = 0, cxx = 0, cyy = 0, czz = 0;
    for (let k = 0; k < 3; k++) {
      const s = Math.min(Math.max(S.scale[i * 3 + k], voxel * 0.7), voxel * 5);
      const w = 1 / (s * s), u = R[k], v = R[3 + k], t = R[6 + k];
      m00 += u * u * w; m01 += u * v * w; m02 += u * t * w; m11 += v * v * w; m12 += v * t * w; m22 += t * t * w;
      cxx += u * u * s * s; cyy += v * v * s * s; czz += t * t * s * s;
    }
    const p = [(S.pos[i * 3] - origin[0]) / voxel, (S.pos[i * 3 + 1] - origin[1]) / voxel, (S.pos[i * 3 + 2] - origin[2]) / voxel];
    const e = [cxx, cyy, czz].map(c => Math.min(6, 2.4 * Math.sqrt(c) / voxel));
    const x0 = Math.max(1, Math.ceil(p[0] - e[0])), x1 = Math.min(nx - 2, Math.floor(p[0] + e[0]));
    const y0 = Math.max(1, Math.ceil(p[1] - e[1])), y1 = Math.min(ny - 2, Math.floor(p[1] + e[1]));
    const z0 = Math.max(1, Math.ceil(p[2] - e[2])), z1 = Math.min(nz - 2, Math.floor(p[2] + e[2]));
    for (let z = z0; z <= z1; z++) for (let y = y0; y <= y1; y++) for (let x = x0; x <= x1; x++) {
      const dx = (x - p[0]) * voxel, dy = (y - p[1]) * voxel, dz = (z - p[2]) * voxel;
      const m = m00 * dx * dx + m11 * dy * dy + m22 * dz * dz + 2 * (m01 * dx * dy + m02 * dx * dz + m12 * dy * dz);
      if (m < 9) field[x + nx * (y + ny * z)] += a * Math.exp(-0.5 * m);
    }
  }
  // reference level = typical density at splat centres, so the slider works at any scale
  const vals = [], step = Math.max(1, Math.floor(S.n / 20000));
  for (let i = 0; i < S.n; i += step) {
    if (S.alpha[i] < 0.3) continue;
    const x = Math.round((S.pos[i * 3] - origin[0]) / voxel), y = Math.round((S.pos[i * 3 + 1] - origin[1]) / voxel), z = Math.round((S.pos[i * 3 + 2] - origin[2]) / voxel);
    if (x >= 0 && y >= 0 && z >= 0 && x < nx && y < ny && z < nz) vals.push(field[x + nx * (y + ny * z)]);
  }
  vals.sort((a, b) => a - b);
  const ref = vals.length ? vals[vals.length >> 1] : 1;
  // share of splat centres that reach a given level
  const solidFraction = level => vals.length ? vals.filter(v => v >= level).length / vals.length : 0;
  return { field, dim, origin, voxel, ref, solidFraction };
}

/* Splats are a shell: fill the interior so only the OUTER surface is extracted. */
function solidify(G, iso, seal) {
  const { field, dim } = G, [nx, ny, nz] = dim, N = field.length;
  const nb = [1, -1, nx, -nx, nx * ny, -nx * ny];
  const border = i => { const x = i % nx, y = (i / nx | 0) % ny, z = i / (nx * ny) | 0; return x === 0 || y === 0 || z === 0 || x === nx - 1 || y === ny - 1 || z === nz - 1; };
  const occ = new Uint8Array(N);
  for (let i = 0; i < N; i++) occ[i] = field[i] >= iso ? 1 : 0;
  // The inside/outside test uses a low "seal" level so a high Density can tighten the
  // surface without letting the outside leak into the hollow centre of the splat shell.
  const wall = new Uint8Array(N);
  for (let i = 0; i < N; i++) wall[i] = field[i] >= seal ? 1 : 0;
  // morphological closing radius seals small gaps before flooding from outside
  const closed = wall.slice();
  let front = [];
  for (let i = 0; i < N; i++) if (wall[i]) front.push(i);
  for (let r = 0; r < 2; r++) {
    const next = [];
    for (const i of front) if (!border(i)) for (const d of nb) if (!closed[i + d]) { closed[i + d] = 1; next.push(i + d); }
    front = next;
  }
  const out = new Uint8Array(N);
  const queue = new Int32Array(N);
  let head = 0, tail = 0;
  out[0] = 1; queue[tail++] = 0;
  while (head < tail) {
    const i = queue[head++];
    const x = i % nx, y = (i / nx | 0) % ny, z = i / (nx * ny) | 0;
    const push = j => { if (!out[j] && !closed[j]) { out[j] = 1; queue[tail++] = j; } };
    if (x > 0) push(i - 1); if (x < nx - 1) push(i + 1); if (y > 0) push(i - nx); if (y < ny - 1) push(i + nx); if (z > 0) push(i - nx * ny); if (z < nz - 1) push(i + nx * ny);
  }
  // give the outside its closing margin back
  front = Array.from(queue.subarray(0, tail));
  for (let r = 0; r < 4; r++) {
    const next = [];
    for (const i of front) for (const d of nb) { const j = i + d; if (j >= 0 && j < N && !out[j] && !occ[j]) { out[j] = 1; next.push(j); } }
    front = next;
  }
  const f = new Float32Array(N);
  for (let i = 0; i < N; i++) f[i] = out[i] ? Math.min(field[i], iso * 0.98) : Math.max(Math.min(field[i], iso * 2), occ[i] ? iso : iso * 2);
  // three separable blur passes remove stair steps and ring artefacts
  const tmp = new Float32Array(N);
  for (const s of [1, nx, nx * ny, 1, nx, nx * ny, 1, nx, nx * ny]) {
    tmp.set(f);
    for (let i = s; i < N - s; i++) f[i] = 0.2 * tmp[i - s] + 0.6 * tmp[i] + 0.2 * tmp[i + s];
  }
  return f;
}

/* ---------------- [C] MARCHING CUBES ---------------- */
function marchingCubes(f, dim, origin, voxel, iso) {
  const [nx, ny, nz] = dim;
  const verts = [], tris = [];
  const cache = new Map();
  const CORNER = [[0,0,0],[1,0,0],[1,1,0],[0,1,0],[0,0,1],[1,0,1],[1,1,1],[0,1,1]];
  const EDGE = [[0,1],[1,2],[2,3],[3,0],[4,5],[5,6],[6,7],[7,4],[0,4],[1,5],[2,6],[3,7]];
  const offs = CORNER.map(c => c[0] + nx * (c[1] + ny * c[2]));
  const val = new Float64Array(8), ev = new Int32Array(12);
  for (let z = 0; z < nz - 1; z++) {
    if (z % 8 === 0) progress('Extracting surface', 0.4 + z / nz * 0.2);
    for (let y = 0; y < ny - 1; y++) for (let x = 0; x < nx - 1; x++) {
      const base = x + nx * (y + ny * z);
      let code = 0;
      for (let c = 0; c < 8; c++) { val[c] = f[base + offs[c]]; if (val[c] < iso) code |= 1 << c; }
      const bits = EDGE_TABLE[code];
      if (!bits) continue;
      for (let e = 0; e < 12; e++) {
        if (!(bits & (1 << e))) continue;
        let a = EDGE[e][0], b = EDGE[e][1];
        if (offs[a] > offs[b]) { const t = a; a = b; b = t; }
        const ia = base + offs[a], d = offs[b] - offs[a];
        const key = ia * 3 + (d === 1 ? 0 : d === nx ? 1 : 2);
        let v = cache.get(key);
        if (v === undefined) {
          let t = (iso - val[a]) / (val[b] - val[a]);
          t = t > 0.02 ? (t < 0.98 ? t : 0.98) : 0.02;
          v = verts.length / 3;
          for (let k = 0; k < 3; k++) verts.push(origin[k] + voxel * ((k === 0 ? x : k === 1 ? y : z) + CORNER[a][k] + t * (CORNER[b][k] - CORNER[a][k])));
          cache.set(key, v);
        }
        ev[e] = v;
      }
      for (let t = code * 16; TRI_TABLE[t] !== -1; t += 3) tris.push(ev[TRI_TABLE[t]], ev[TRI_TABLE[t + 1]], ev[TRI_TABLE[t + 2]]); // outward winding
    }
  }
  return { verts, tris };
}

/* ---------------- [D] MESH CLEANING ---------------- */
function largestComponent(m) {
  const nv = m.verts.length / 3, par = new Int32Array(nv);
  for (let i = 0; i < nv; i++) par[i] = i;
  const find = i => { while (par[i] !== i) { par[i] = par[par[i]]; i = par[i]; } return i; };
  for (let t = 0; t < m.tris.length; t += 3) {
    const a = find(m.tris[t]); par[find(m.tris[t + 1])] = a; par[find(m.tris[t + 2])] = a;
  }
  const size = new Map();
  for (let t = 0; t < m.tris.length; t += 3) { const r = find(m.tris[t]); size.set(r, (size.get(r) || 0) + 1); }
  let best = -1, bs = 0;
  size.forEach((s, r) => { if (s > bs) { bs = s; best = r; } });
  const tris = [];
  for (let t = 0; t < m.tris.length; t += 3) if (find(m.tris[t]) === best) tris.push(m.tris[t], m.tris[t + 1], m.tris[t + 2]);
  return compact({ verts: m.verts, tris });
}
function compact(m) {
  const remap = new Int32Array(m.verts.length / 3).fill(-1), verts = [];
  const tris = m.tris.map(i => {
    if (remap[i] < 0) { remap[i] = verts.length / 3; verts.push(m.verts[i * 3], m.verts[i * 3 + 1], m.verts[i * 3 + 2]); }
    return remap[i];
  });
  return { verts, tris };
}
/* close boundary loops with a centre fan */
function fillHoles(m) {
  const nv = m.verts.length / 3, edges = new Set();
  for (let t = 0; t < m.tris.length; t += 3) for (let k = 0; k < 3; k++) edges.add(m.tris[t + k] * nv + m.tris[t + (k + 1) % 3]);
  const next = new Map();
  edges.forEach(e => { const a = Math.floor(e / nv), b = e % nv; if (!edges.has(b * nv + a)) next.set(b, a); });
  const seen = new Set();
  next.forEach((_, start) => {
    if (seen.has(start)) return;
    const loop = []; let v = start;
    while (v !== undefined && !seen.has(v)) { seen.add(v); loop.push(v); v = next.get(v); }
    if (v !== start || loop.length < 3 || loop.length > 400) return;
    if (loop.length === 3) { m.tris.push(loop[0], loop[1], loop[2]); return; }
    const c = [0, 0, 0];
    loop.forEach(i => { for (let k = 0; k < 3; k++) c[k] += m.verts[i * 3 + k] / loop.length; });
    const ci = m.verts.length / 3; m.verts.push(c[0], c[1], c[2]);
    for (let i = 0; i < loop.length; i++) m.tris.push(loop[i], loop[(i + 1) % loop.length], ci);
  });
  return m;
}
/* Taubin smoothing: smooths without shrinking */
function smooth(m, iters) {
  const nv = m.verts.length / 3;
  let p = Float64Array.from(m.verts);
  for (let it = 0; it < iters * 2; it++) {
    const lam = it % 2 ? -0.53 : 0.5;
    const acc = new Float64Array(nv * 3), cnt = new Int32Array(nv);
    for (let t = 0; t < m.tris.length; t += 3) for (let k = 0; k < 3; k++) {
      const a = m.tris[t + k], b = m.tris[t + (k + 1) % 3], c = m.tris[t + (k + 2) % 3];
      for (let d = 0; d < 3; d++) acc[a * 3 + d] += p[b * 3 + d] + p[c * 3 + d];
      cnt[a] += 2;
    }
    for (let i = 0; i < nv; i++) if (cnt[i]) for (let d = 0; d < 3; d++) p[i * 3 + d] += lam * (acc[i * 3 + d] / cnt[i] - p[i * 3 + d]);
  }
  m.verts = Array.from(p);
  return m;
}
/* Quadric error decimation by edge collapse (threshold passes) */
function decimate(m, target) {
  const nv = m.verts.length / 3, P = m.verts.slice(), T = m.tris.slice(), nt = T.length / 3;
  if (nt <= target) return m;
  const Q = new Float64Array(nv * 10), dead = new Uint8Array(nt);
  const vf = Array.from({ length: nv }, () => []);
  const fnormal = (a, b, c) => {
    const ux = P[b*3]-P[a*3], uy = P[b*3+1]-P[a*3+1], uz = P[b*3+2]-P[a*3+2], vx = P[c*3]-P[a*3], vy = P[c*3+1]-P[a*3+1], vz = P[c*3+2]-P[a*3+2];
    const x = uy*vz-uz*vy, y = uz*vx-ux*vz, z = ux*vy-uy*vx, l = Math.hypot(x, y, z) || 1e-30;
    return [x/l, y/l, z/l];
  };
  let scale = 0;
  for (let t = 0; t < nt; t++) {
    const a = T[t*3], b = T[t*3+1], c = T[t*3+2];
    vf[a].push(t); vf[b].push(t); vf[c].push(t);
    const [x, y, z] = fnormal(a, b, c), d = -(x*P[a*3] + y*P[a*3+1] + z*P[a*3+2]);
    const q = [x*x, x*y, x*z, x*d, y*y, y*z, y*d, z*z, z*d, d*d];
    for (const v of [a, b, c]) for (let k = 0; k < 10; k++) Q[v*10+k] += q[k];
    scale += Math.hypot(P[a*3]-P[b*3], P[a*3+1]-P[b*3+1], P[a*3+2]-P[b*3+2]);
  }
  scale /= nt;
  const err = (q, x, y, z) => q[0]*x*x + 2*q[1]*x*y + 2*q[2]*x*z + 2*q[3]*x + q[4]*y*y + 2*q[5]*y*z + 2*q[6]*y + q[7]*z*z + 2*q[8]*z + q[9];
  const q = new Float64Array(10);
  const best = (a, b) => {
    for (let k = 0; k < 10; k++) q[k] = Q[a*10+k] + Q[b*10+k];
    const cand = [[(P[a*3]+P[b*3])/2, (P[a*3+1]+P[b*3+1])/2, (P[a*3+2]+P[b*3+2])/2], [P[a*3], P[a*3+1], P[a*3+2]], [P[b*3], P[b*3+1], P[b*3+2]]];
    let e = Infinity, p = null;
    for (const c of cand) { const v = err(q, c[0], c[1], c[2]); if (v < e) { e = v; p = c; } }
    return [e, p];
  };
  const neighbours = v => { const s = new Set(); for (const f of vf[v]) if (!dead[f]) for (let k = 0; k < 3; k++) s.add(T[f*3+k]); s.delete(v); return s; };
  const flips = (v, other, p) => {
    for (const f of vf[v]) {
      if (dead[f]) continue;
      const i = [T[f*3], T[f*3+1], T[f*3+2]];
      if (i.includes(other)) continue;
      const before = fnormal(i[0], i[1], i[2]);
      const save = [P[v*3], P[v*3+1], P[v*3+2]];
      P[v*3] = p[0]; P[v*3+1] = p[1]; P[v*3+2] = p[2];
      const after = fnormal(i[0], i[1], i[2]);
      P[v*3] = save[0]; P[v*3+1] = save[1]; P[v*3+2] = save[2];
      if (before[0]*after[0] + before[1]*after[1] + before[2]*after[2] < 0.3) return true;
    }
    return false;
  };
  let alive = nt;
  for (let pass = 0; pass < 40 && alive > target; pass++) {
    progress('Cleaning mesh: simplifying', 0.68 + pass / 40 * 0.2);
    const limit = scale * scale * 1e-5 * Math.pow(1.6, pass);
    for (let t = 0; t < nt && alive > target; t++) {
      if (dead[t]) continue;
      for (let k = 0; k < 3; k++) {
        const a = T[t*3+k], b = T[t*3+(k+1)%3];
        const [e, p] = best(a, b);
        if (e > limit) continue;
        const na = neighbours(a), nb = neighbours(b);
        let shared = 0; na.forEach(v => { if (nb.has(v)) shared++; });
        if (shared !== 2 || na.size + nb.size < 8) continue;       // keeps the surface manifold
        if (flips(a, b, p) || flips(b, a, p)) continue;
        P[a*3] = p[0]; P[a*3+1] = p[1]; P[a*3+2] = p[2];
        for (let j = 0; j < 10; j++) Q[a*10+j] += Q[b*10+j];
        for (const f of vf[b]) {
          if (dead[f]) continue;
          if (T[f*3] === a || T[f*3+1] === a || T[f*3+2] === a) { dead[f] = 1; alive--; continue; }
          for (let j = 0; j < 3; j++) if (T[f*3+j] === b) T[f*3+j] = a;
          vf[a].push(f);
        }
        vf[a] = vf[a].filter(f => !dead[f]); vf[b] = [];
        break;
      }
    }
  }
  const tris = [];
  for (let t = 0; t < nt; t++) if (!dead[t]) tris.push(T[t*3], T[t*3+1], T[t*3+2]);
  return compact({ verts: P, tris });
}

function vertexNormals(P, T) {
  const N = new Float32Array(P.length);
  for (let t = 0; t < T.length; t += 3) {
    const a = T[t]*3, b = T[t+1]*3, c = T[t+2]*3;
    const ux = P[b]-P[a], uy = P[b+1]-P[a+1], uz = P[b+2]-P[a+2], vx = P[c]-P[a], vy = P[c+1]-P[a+1], vz = P[c+2]-P[a+2];
    const x = uy*vz-uz*vy, y = uz*vx-ux*vz, z = ux*vy-uy*vx;
    for (const i of [a, b, c]) { N[i] += x; N[i+1] += y; N[i+2] += z; }
  }
  for (let i = 0; i < N.length; i += 3) { const l = Math.hypot(N[i], N[i+1], N[i+2]) || 1; N[i] /= l; N[i+1] /= l; N[i+2] /= l; }
  return N;
}

/* per-vertex curvature, positive in cavities */
function curvature(P, N, T) {
  const nv = P.length / 3, acc = new Float32Array(nv), cnt = new Float32Array(nv);
  for (let t = 0; t < T.length; t += 3) for (let k = 0; k < 3; k++) for (const o of [1, 2]) {
    const a = T[t+k], b = T[t+(k+o)%3];
    const x = P[b*3]-P[a*3], y = P[b*3+1]-P[a*3+1], z = P[b*3+2]-P[a*3+2], l = Math.hypot(x, y, z) || 1;
    acc[a] += (x*N[a*3] + y*N[a*3+1] + z*N[a*3+2]) / l; cnt[a]++;
  }
  for (let i = 0; i < nv; i++) acc[i] /= cnt[i] || 1;
  const out = acc.slice(), n2 = cnt.slice().fill(1);
  for (let t = 0; t < T.length; t += 3) for (let k = 0; k < 3; k++) { const a = T[t+k], b = T[t+(k+1)%3]; out[a] += acc[b]; n2[a]++; out[b] += acc[a]; n2[b]++; }
  for (let i = 0; i < nv; i++) out[i] /= n2[i];
  return out;
}

async function construct(density) {
  progress('Building density field', 0);
  const auto = autoSettings(SPL);
  const G = await buildDensity(SPL, auto);
  VOXEL = G.voxel;
  const iso = density * G.ref;
  progress('Building density field: filling interior', 0.36);
  if (G.solidFraction(iso) < 0.03) throw new Error('No surface was produced at this density. Try lowering the Density slider.');
  const f = solidify(G, iso, Math.min(iso, 0.2 * G.ref));
  let mesh = marchingCubes(f, G.dim, G.origin, G.voxel, iso);
  if (mesh.tris.length < 12) throw new Error('No surface was produced at this density. Try lowering the Density slider.');
  progress('Cleaning mesh: removing floaters', 0.62);
  mesh = largestComponent(mesh);
  progress('Cleaning mesh: filling holes and smoothing', 0.65);
  mesh = smooth(fillHoles(mesh), 8);
  mesh = decimate(mesh, auto.target);
  mesh = fillHoles(largestComponent(mesh));
  mesh = smooth(mesh, 3);
  progress('Cleaning mesh: normals and colours', 0.9);
  const P = Float32Array.from(mesh.verts), T = Uint32Array.from(mesh.tris);
  const N = vertexNormals(P, T);
  SAMPLER = buildSampler(SPL, VOXEL);
  const nv = P.length / 3;
  const colors = new Float32Array(nv * 3), offset = new Float32Array(nv), c = [0, 0, 0];
  for (let i = 0; i < nv; i++) {
    offset[i] = surfaceOffset(SAMPLER, P[i*3], P[i*3+1], P[i*3+2], N[i*3], N[i*3+1], N[i*3+2]);
    const o = offset[i];
    sampleColor(SAMPLER, P[i*3] + N[i*3]*o, P[i*3+1] + N[i*3+1]*o, P[i*3+2] + N[i*3+2]*o, N[i*3], N[i*3+1], N[i*3+2], c);
    colors.set(c, i * 3);
  }
  return { P, N, T, colors, offset, curv: curvature(P, N, T), voxel: VOXEL };
}

/* ---------------- [E] UV UNWRAP (normal-based charts + packing) ---------------- */
function unwrap(P, T, W, H) {
  const nt = T.length / 3;
  progress('UV unwrap: segmenting charts', 0.02);
  const fn = new Float32Array(nt * 3), area = new Float32Array(nt);
  let total = 0;
  for (let t = 0; t < nt; t++) {
    const a = T[t*3]*3, b = T[t*3+1]*3, c = T[t*3+2]*3;
    const ux = P[b]-P[a], uy = P[b+1]-P[a+1], uz = P[b+2]-P[a+2], vx = P[c]-P[a], vy = P[c+1]-P[a+1], vz = P[c+2]-P[a+2];
    const x = uy*vz-uz*vy, y = uz*vx-ux*vz, z = ux*vy-uy*vx, l = Math.hypot(x, y, z);
    fn.set(l ? [x/l, y/l, z/l] : [0, 0, 1], t * 3);
    area[t] = l / 2; total += l / 2;
  }
  const adj = new Int32Array(nt * 3).fill(-1), em = new Map(), nv = P.length / 3;
  for (let t = 0; t < nt; t++) for (let k = 0; k < 3; k++) {
    const a = T[t*3+k], b = T[t*3+(k+1)%3], key = a < b ? a*nv+b : b*nv+a;
    const o = em.get(key);
    if (o === undefined) em.set(key, t*3+k); else { adj[t*3+k] = o / 3 | 0; adj[o] = t; }
  }
  const dot = (t, n) => fn[t*3]*n[0] + fn[t*3+1]*n[1] + fn[t*3+2]*n[2];
  const chart = new Int32Array(nt).fill(-1);
  let charts = [];
  const order = Array.from({ length: nt }, (_, i) => i).sort((a, b) => area[b] - area[a]);
  const COS = Math.cos(58 * Math.PI / 180);
  for (const seed of order) {
    if (chart[seed] >= 0) continue;
    const id = charts.length, faces = [seed], sum = [0, 0, 0];
    const seedN = [fn[seed*3], fn[seed*3+1], fn[seed*3+2]];
    chart[seed] = id;
    for (let h = 0; h < faces.length; h++) {
      const t = faces[h];
      for (let k = 0; k < 3; k++) sum[k] += fn[t*3+k] * area[t];
      const l = Math.hypot(...sum) || 1, avg = sum.map(v => v / l);
      for (let k = 0; k < 3; k++) {
        const o = adj[t*3+k];
        if (o >= 0 && chart[o] < 0 && dot(o, avg) > COS && dot(o, seedN) > 0.25) { chart[o] = id; faces.push(o); }
      }
    }
    charts.push({ faces });
  }
  const chartNormal = faces => {
    const s = [0, 0, 0];
    for (const t of faces) for (let k = 0; k < 3; k++) s[k] += fn[t*3+k] * area[t];
    const l = Math.hypot(...s) || 1; return s.map(v => v / l);
  };
  // merge small charts into a compatible neighbour
  charts.forEach(c => c.n = chartNormal(c.faces));
  for (let i = charts.length - 1; i >= 0; i--) {
    const c = charts[i];
    if (!c.faces.length || c.faces.length > 40) continue;
    const near = new Set();
    for (const t of c.faces) for (let k = 0; k < 3; k++) { const o = adj[t*3+k]; if (o >= 0 && chart[o] !== i) near.add(chart[o]); }
    let best = -1, bs = -1;
    near.forEach(j => {
      const n = charts[j].n; let min = 1;
      for (const t of c.faces) min = Math.min(min, dot(t, n));
      if (min > 0.2 && charts[j].faces.length > bs) { bs = charts[j].faces.length; best = j; }
    });
    if (best >= 0) { for (const t of c.faces) { chart[t] = best; charts[best].faces.push(t); } c.faces = []; }
  }
  // project each chart and split off faces that would flip or overlap
  progress('UV unwrap: projecting charts', 0.35);
  const texel = Math.sqrt(total / (W * H * 0.55));       // world size of one texel
  const done = [];
  const queue = charts.filter(c => c.faces.length).map(c => c.faces);
  while (queue.length) {
    const faces = queue.pop();
    const n = chartNormal(faces);
    const up = Math.abs(n[1]) < 0.9 ? [0, 1, 0] : [1, 0, 0];
    let ux = up[1]*n[2]-up[2]*n[1], uy = up[2]*n[0]-up[0]*n[2], uz = up[0]*n[1]-up[1]*n[0];
    const ul = Math.hypot(ux, uy, uz) || 1; ux /= ul; uy /= ul; uz /= ul;
    const vx = n[1]*uz-n[2]*uy, vy = n[2]*ux-n[0]*uz, vz = n[0]*uy-n[1]*ux;
    const uv = new Map();
    const proj = i => {
      let p = uv.get(i);
      if (!p) { p = [P[i*3]*ux + P[i*3+1]*uy + P[i*3+2]*uz, P[i*3]*vx + P[i*3+1]*vy + P[i*3+2]*vz]; uv.set(i, p); }
      return p;
    };
    let x0 = 1e30, y0 = 1e30, x1 = -1e30, y1 = -1e30, fa = 0;
    for (const t of faces) { for (let k = 0; k < 3; k++) { const p = proj(T[t*3+k]); x0 = Math.min(x0, p[0]); y0 = Math.min(y0, p[1]); x1 = Math.max(x1, p[0]); y1 = Math.max(y1, p[1]); } fa += area[t]; }
    let cell = Math.max(Math.sqrt(fa / faces.length) / 4, texel);
    cell = Math.max(cell, Math.max(x1 - x0, y1 - y0) / 1500);
    const gw = Math.ceil((x1 - x0) / cell) + 1, gh = Math.ceil((y1 - y0) / cell) + 1;
    const owner = new Int32Array(gw * gh).fill(-1);
    const keep = [], reject = [];
    for (const t of faces) {
      const a = proj(T[t*3]), b = proj(T[t*3+1]), c = proj(T[t*3+2]);
      const den = (b[0]-a[0])*(c[1]-a[1]) - (c[0]-a[0])*(b[1]-a[1]);
      if (faces.length > 1 && (den <= 0 || dot(t, n) < 0.12)) { reject.push(t); continue; }
      const cells = [];
      let hit = false;
      const gx0 = Math.floor((Math.min(a[0], b[0], c[0]) - x0) / cell), gx1 = Math.floor((Math.max(a[0], b[0], c[0]) - x0) / cell);
      const gy0 = Math.floor((Math.min(a[1], b[1], c[1]) - y0) / cell), gy1 = Math.floor((Math.max(a[1], b[1], c[1]) - y0) / cell);
      for (let y = gy0; y <= gy1 && !hit; y++) for (let x = gx0; x <= gx1; x++) {
        const px = x0 + (x + 0.5) * cell, py = y0 + (y + 0.5) * cell;
        const w0 = ((b[0]-px)*(c[1]-py) - (c[0]-px)*(b[1]-py)) / den, w1 = ((c[0]-px)*(a[1]-py) - (a[0]-px)*(c[1]-py)) / den;
        if (w0 > 1e-5 && w1 > 1e-5 && 1 - w0 - w1 > 1e-5) {
          const o = owner[y * gw + x];
          if (o >= 0) {
            // neighbours share an edge and may graze the same sample; anything else is an overlap
            const shared = [T[t*3], T[t*3+1], T[t*3+2]].filter(v => v === T[o*3] || v === T[o*3+1] || v === T[o*3+2]).length;
            if (shared < 1) { hit = true; break; }
          }
          cells.push(y * gw + x);
        }
      }
      if (hit) { reject.push(t); continue; }
      for (const k of cells) owner[k] = t;
      keep.push(t);
    }
    if (!keep.length) { keep.push(reject.shift()); }
    done.push({ faces: keep, uv });
    if (reject.length) {
      const left = new Set(reject);
      while (left.size) {
        const s = left.values().next().value; left.delete(s);
        const part = [s];
        for (let h = 0; h < part.length; h++) for (let k = 0; k < 3; k++) { const o = adj[part[h]*3+k]; if (o >= 0 && left.has(o) && dot(o, [fn[s*3], fn[s*3+1], fn[s*3+2]]) > 0.5) { left.delete(o); part.push(o); } }
        queue.push(part);
      }
    }
  }
  // rotate each island to its tightest box
  progress('UV unwrap: packing islands', 0.7);
  const islands = done.map(c => {
    const pts = Array.from(c.uv.values()), ids = new Set();
    for (const t of c.faces) for (let k = 0; k < 3; k++) ids.add(T[t*3+k]);
    const use = Array.from(ids, i => c.uv.get(i));
    let best = null;
    for (let a = 0; a < 90; a += 7.5) {
      const cs = Math.cos(a * Math.PI / 180), sn = Math.sin(a * Math.PI / 180);
      let x0 = 1e30, y0 = 1e30, x1 = -1e30, y1 = -1e30;
      for (const p of use) { const x = p[0]*cs - p[1]*sn, y = p[0]*sn + p[1]*cs; if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; }
      const s = (x1 - x0) * (y1 - y0);
      if (!best || s < best.s) best = { s, cs, sn, x0, y0, w: x1 - x0, h: y1 - y0 };
    }
    const turn = best.h > best.w;
    return { c, ids, cs: best.cs, sn: best.sn, x0: best.x0, y0: best.y0, rw: best.w, rh: best.h, turn, w: turn ? best.h : best.w, h: turn ? best.w : best.h };
  });
  islands.sort((a, b) => b.h - a.h);
  const pad = Math.max(3, Math.min(16, Math.round(Math.min(W, H) / 256)));
  // skyline (bottom-left) packing at a given texels-per-unit scale
  const pack = scale => {
    let sky = [{ x: 0, y: 0, w: W }];
    const out = [];
    for (const is of islands) {
      const w = Math.ceil(is.w * scale) + 2 * pad, h = Math.ceil(is.h * scale) + 2 * pad;
      if (w > W) return null;
      let bx = -1, by = Infinity;
      for (let i = 0; i < sky.length; i++) {
        const x = sky[i].x; if (x + w > W) break;
        let y = 0;
        for (let j = i; j < sky.length && sky[j].x < x + w; j++) y = Math.max(y, sky[j].y);
        if (y < by) { by = y; bx = x; }
      }
      if (bx < 0 || by + h > H) return null;
      out.push([bx + pad, by + pad]);
      const next = [];
      for (const s of sky) {
        if (s.x + s.w <= bx || s.x >= bx + w) { next.push(s); continue; }
        if (s.x < bx) next.push({ x: s.x, y: s.y, w: bx - s.x });
        if (s.x + s.w > bx + w) next.push({ x: bx + w, y: s.y, w: s.x + s.w - bx - w });
      }
      next.push({ x: bx, y: by + h, w });
      next.sort((a, b) => a.x - b.x);
      sky = next;
    }
    return out;
  };
  let lo = 0, hi = Math.sqrt(W * H / total) * 2, layout = null, used = 0;
  for (let it = 0; it < 22; it++) {
    const mid = (lo + hi) / 2, r = pack(mid);
    if (r) { lo = mid; layout = r; used = mid; } else hi = mid;
  }
  if (!layout) throw new Error('UV islands do not fit at this texture size. Increase the texture width and height.');
  const uvs = new Float32Array(nt * 6);
  let cover = 0;
  islands.forEach((is, i) => {
    const [ox, oy] = layout[i];
    for (const t of is.c.faces) for (let k = 0; k < 3; k++) {
      const p = is.c.uv.get(T[t*3+k]);
      let x = p[0]*is.cs - p[1]*is.sn - is.x0, y = p[0]*is.sn + p[1]*is.cs - is.y0;
      if (is.turn) { const tx = x; x = is.rh - y; y = tx; }
      uvs[t*6+k*2] = (ox + x * used) / W; uvs[t*6+k*2+1] = (oy + y * used) / H;
      chart[t] = i;
    }
  });
  for (let t = 0; t < nt; t++) {
    const u = t * 6;
    cover += Math.abs((uvs[u+2]-uvs[u])*(uvs[u+5]-uvs[u+1]) - (uvs[u+4]-uvs[u])*(uvs[u+3]-uvs[u+1])) / 2;
  }
  return { uvs, chart, islands: islands.length, coverage: cover * 100 };
}

/* ---------------- [F2] DISPLACEMENT from splat GEOMETRY (never from colour) ----------------
   For a surface point p with normal n, find where the Gaussians really sit along n.
   A flat splat is a small disc: intersect the line p + t*n with its plane and weight
   the hit by the Gaussian falloff inside the disc. A round splat votes with the height
   of its centre. Two robust re-weighting passes reject floaters and back-side layers. */
const HS = { t: new Float64Array(4096), w: new Float64Array(4096), stamp: null, tick: 0 };
function splatNormals(A) {                      // smallest axis of each splat, 0 if round
  if (A.normals) return A.normals;
  const S = A.S, out = new Float32Array(S.n * 3);
  for (let i = 0; i < S.n; i++) {
    const s = [S.scale[i*3], S.scale[i*3+1], S.scale[i*3+2]];
    const k = s[0] <= s[1] && s[0] <= s[2] ? 0 : s[1] <= s[2] ? 1 : 2;
    const mid = s.slice().sort((a, b) => a - b)[1];
    if (s[k] > mid * 0.6) continue;
    const R = rotationMatrix(S.quat, i);
    out[i*3] = R[k]; out[i*3+1] = R[3+k]; out[i*3+2] = R[6+k];
  }
  return A.normals = out;
}
function sampleHeight(A, px, py, pz, nx, ny, nz, guess) {
  const { S, inv, min, cell, dim, start, items, voxel } = A;
  const NS = splatNormals(A), range = voxel * 3.5, pos = S.pos;
  if (!HS.stamp || HS.stamp.length !== S.n) HS.stamp = new Int32Array(S.n);
  const tick = ++HS.tick;
  let count = 0, lastCell = -1;
  for (let step = 0; step < 3; step++) {
    const o = guess + (step === 0 ? 0 : step === 1 ? cell * 0.7 : -cell * 0.7);
    const cx = Math.floor((px + nx*o - min[0]) / cell), cy = Math.floor((py + ny*o - min[1]) / cell), cz = Math.floor((pz + nz*o - min[2]) / cell);
    if (cx < 0 || cy < 0 || cz < 0 || cx >= dim[0] || cy >= dim[1] || cz >= dim[2]) continue;
    const c = cx + dim[0] * (cy + dim[1] * cz);
    if (c === lastCell) continue;
    lastCell = c;
    for (let k = start[c]; k < start[c+1] && count < 4096; k++) {
      const i = items[k];
      if (HS.stamp[i] === tick) continue;
      HS.stamp[i] = tick;
      if (S.alpha[i] < 0.08) continue;
      const dx = pos[i*3] - px, dy = pos[i*3+1] - py, dz = pos[i*3+2] - pz;
      const mx = NS[i*3], my = NS[i*3+1], mz = NS[i*3+2], nm = nx*mx + ny*my + nz*mz;
      let t, weight;
      const q = i * 6;
      if (Math.abs(nm) > 0.35) t = (dx*mx + dy*my + dz*mz) / nm;          // disc facing the ray
      else if (mx || my || mz) continue;                                  // edge-on disc: ignore
      else t = dx*nx + dy*ny + dz*nz;                                     // round splat
      if (Math.abs(t) > range) continue;
      const ex = nx*t - dx, ey = ny*t - dy, ez = nz*t - dz;
      let m = inv[q]*ex*ex + inv[q+3]*ey*ey + inv[q+5]*ez*ez + 2*(inv[q+1]*ex*ey + inv[q+2]*ex*ez + inv[q+4]*ey*ez);
      if (!(mx || my || mz)) { const lat = dx*dx + dy*dy + dz*dz - t*t; m = lat / (voxel*voxel*0.6); }
      if (m > 16) continue;
      weight = S.alpha[i] * Math.exp(-0.5 * m);
      HS.t[count] = t; HS.w[count] = weight; count++;
    }
  }
  if (!count) return NaN;
  let centre = guess, width = voxel * 1.5;
  for (let pass = 0; pass < 3; pass++) {
    let sum = 0, val = 0;
    for (let k = 0; k < count; k++) {
      const d = (HS.t[k] - centre) / width, w = HS.w[k] * Math.exp(-0.5 * d * d);
      sum += w; val += w * HS.t[k];
    }
    if (sum < 1e-9) return NaN;
    centre = val / sum;
    width = voxel * (pass === 0 ? 0.8 : 0.5);
  }
  return Math.max(-range, Math.min(range, centre));
}

/* pad a height map into the gutters, then find a symmetric range for 16-bit storage */
function finishHeight(h, W, H, passes) {
  const mags = [], step = Math.max(1, Math.floor(W * H / 200000));
  for (let i = 0; i < W * H; i += step) if (h[i] === h[i]) mags.push(Math.abs(h[i]));
  mags.sort((a, b) => a - b);
  const range = Math.max(mags.length ? mags[Math.floor((mags.length - 1) * 0.995)] : 0, 1e-6);
  let front = [];
  for (let i = 0; i < W * H; i++) if (h[i] === h[i]) {
    const x = i % W;
    if ((x > 0 && h[i-1] !== h[i-1]) || (x < W-1 && h[i+1] !== h[i+1]) || (i >= W && h[i-W] !== h[i-W]) || (i < W*(H-1) && h[i+W] !== h[i+W])) front.push(i);
  }
  for (let p = 0; p < passes && front.length; p++) {
    const next = [];
    for (const i of front) {
      const x = i % W;
      for (const j of [x > 0 ? i-1 : -1, x < W-1 ? i+1 : -1, i-W, i+W]) {
        if (j < 0 || j >= W * H || h[j] === h[j]) continue;
        h[j] = h[i]; next.push(j);
      }
    }
    front = next;
  }
  for (let i = 0; i < W * H; i++) h[i] = h[i] === h[i] ? Math.max(-range, Math.min(range, h[i])) : 0;
  return { h, range };
}

/* ---------------- [F] BAKER (one horizontal band per worker) ---------------- */
function bakeBand(job) {
  const { W, H, y0, y1, P, N, T, uvs, offset } = job;
  const rows = y1 - y0;
  const rgba = new Uint8ClampedArray(W * rows * 4);
  const strength = new Float32Array(W * rows).fill(-1e9);
  const height = job.disp ? new Float32Array(W * rows).fill(NaN) : null;
  const nt = T.length / 3, c = [0, 0, 0];
  let last = Date.now();
  for (let t = 0; t < nt; t++) {
    if (t % 500 === 0 && Date.now() - last > 120) { progress('Baking', t / nt); last = Date.now(); }
    const u = t * 6;
    const ax = uvs[u] * W, ay = uvs[u+1] * H, bx = uvs[u+2] * W, by = uvs[u+3] * H, cx = uvs[u+4] * W, cy = uvs[u+5] * H;
    const den = (bx-ax)*(cy-ay) - (cx-ax)*(by-ay);
    if (Math.abs(den) < 1e-9) continue;
    const minY = Math.max(y0, Math.floor(Math.min(ay, by, cy) - 1)), maxY = Math.min(y1 - 1, Math.ceil(Math.max(ay, by, cy) + 1));
    if (maxY < minY) continue;
    const minX = Math.max(0, Math.floor(Math.min(ax, bx, cx) - 1)), maxX = Math.min(W - 1, Math.ceil(Math.max(ax, bx, cx) + 1));
    // edge lengths, to accept texels within ~0.7px outside the triangle
    const h0 = Math.abs(den) / (Math.hypot(cx-bx, cy-by) || 1), h1 = Math.abs(den) / (Math.hypot(ax-cx, ay-cy) || 1), h2 = Math.abs(den) / (Math.hypot(bx-ax, by-ay) || 1);
    const ia = T[t*3], ib = T[t*3+1], ic = T[t*3+2];
    for (let y = minY; y <= maxY; y++) for (let x = minX; x <= maxX; x++) {
      const px = x + 0.5, py = y + 0.5;
      let w0 = ((bx-px)*(cy-py) - (cx-px)*(by-py)) / den, w1 = ((cx-px)*(ay-py) - (ax-px)*(cy-py)) / den, w2 = 1 - w0 - w1;
      const inside = Math.min(w0 * h0, w1 * h1, w2 * h2);       // signed distance in texels
      if (inside < -0.75) continue;
      const k = (y - y0) * W + x;
      const score = Math.min(inside, 0);
      if (score <= strength[k]) continue;                        // real coverage beats the margin
      strength[k] = score;
      if (w0 < 0) w0 = 0; if (w1 < 0) w1 = 0; if (w2 < 0) w2 = 0;
      const s = w0 + w1 + w2; w0 /= s; w1 /= s; w2 /= s;
      let nx = N[ia*3]*w0 + N[ib*3]*w1 + N[ic*3]*w2, ny = N[ia*3+1]*w0 + N[ib*3+1]*w1 + N[ic*3+1]*w2, nz = N[ia*3+2]*w0 + N[ib*3+2]*w1 + N[ic*3+2]*w2;
      const l = Math.hypot(nx, ny, nz) || 1; nx /= l; ny /= l; nz /= l;
      const o = offset[ia]*w0 + offset[ib]*w1 + offset[ic]*w2;
      sampleColor(SAMPLER, P[ia*3]*w0 + P[ib*3]*w1 + P[ic*3]*w2 + nx*o, P[ia*3+1]*w0 + P[ib*3+1]*w1 + P[ic*3+1]*w2 + ny*o, P[ia*3+2]*w0 + P[ib*3+2]*w1 + P[ic*3+2]*w2 + nz*o, nx, ny, nz, c);
      rgba[k*4] = c[0]*255; rgba[k*4+1] = c[1]*255; rgba[k*4+2] = c[2]*255; rgba[k*4+3] = 255;
      if (height) height[k] = sampleHeight(SAMPLER, P[ia*3]*w0 + P[ib*3]*w1 + P[ic*3]*w2, P[ia*3+1]*w0 + P[ib*3+1]*w1 + P[ic*3+1]*w2, P[ia*3+2]*w0 + P[ib*3+2]*w1 + P[ic*3+2]*w2, nx, ny, nz, o);
    }
  }
  return { rgba, height };
}
/* grow islands outwards into empty texels, then flat-fill what is left */
function dilate(rgba, W, H, passes) {
  let front = [];
  for (let i = 0; i < W * H; i++) {
    if (!rgba[i*4+3]) continue;
    const x = i % W;
    if ((x > 0 && !rgba[i*4-1]) || (x < W-1 && !rgba[i*4+7]) || (i >= W && !rgba[(i-W)*4+3]) || (i < W*(H-1) && !rgba[(i+W)*4+3])) front.push(i);
  }
  for (let p = 0; p < passes && front.length; p++) {
    progress('Padding island edges', p / passes);
    const next = [];
    for (const i of front) {
      const x = i % W;
      for (const j of [x > 0 ? i-1 : -1, x < W-1 ? i+1 : -1, i-W, i+W]) {
        if (j < 0 || j >= W * H || rgba[j*4+3]) continue;
        rgba[j*4] = rgba[i*4]; rgba[j*4+1] = rgba[i*4+1]; rgba[j*4+2] = rgba[i*4+2]; rgba[j*4+3] = 254;
        next.push(j);
      }
    }
    front = next;
  }
  let r = 0, g = 0, b = 0, n = 0;
  for (let i = 0; i < W*H; i += 7) if (rgba[i*4+3] === 255) { r += rgba[i*4]; g += rgba[i*4+1]; b += rgba[i*4+2]; n++; }
  n = n || 1;
  for (let i = 0; i < W*H; i++) {
    if (!rgba[i*4+3]) { rgba[i*4] = r/n; rgba[i*4+1] = g/n; rgba[i*4+2] = b/n; }
    rgba[i*4+3] = 255;
  }
  return rgba;
}

/* ---------------- [G] QUAD CONVERSION (pairs triangles, keeps the UV atlas) ---------------- */
function toQuads(P, T, chart) {
  const nt = T.length / 3, nv = P.length / 3;
  progress('Quad conversion: scoring edges', 0.1);
  const sub = (a, b) => [P[a*3]-P[b*3], P[a*3+1]-P[b*3+1], P[a*3+2]-P[b*3+2]];
  const cross = (u, v) => [u[1]*v[2]-u[2]*v[1], u[2]*v[0]-u[0]*v[2], u[0]*v[1]-u[1]*v[0]];
  const dot = (u, v) => u[0]*v[0] + u[1]*v[1] + u[2]*v[2];
  const norm = u => { const l = Math.hypot(...u) || 1; return [u[0]/l, u[1]/l, u[2]/l]; };
  const fnorm = t => norm(cross(sub(T[t*3+1], T[t*3]), sub(T[t*3+2], T[t*3])));
  const em = new Map(), cand = [];
  for (let t = 0; t < nt; t++) for (let k = 0; k < 3; k++) {
    const a = T[t*3+k], b = T[t*3+(k+1)%3], key = a < b ? a*nv+b : b*nv+a;
    const o = em.get(key);
    if (o === undefined) { em.set(key, t*3+k); continue; }
    const s = o / 3 | 0, ok = o % 3;
    if (chart[s] !== chart[t]) continue;                        // never merge across a UV seam
    // quad: apex of t, edge start, apex of s, edge end
    const quad = [T[t*3+(k+2)%3], a, T[s*3+(ok+2)%3], b];
    const n1 = fnorm(t), n2 = fnorm(s), planar = dot(n1, n2);
    if (planar < 0.5) continue;
    const n = norm([n1[0]+n2[0], n1[1]+n2[1], n1[2]+n2[2]]);
    let convex = true, dev = 0;
    for (let i = 0; i < 4; i++) {
      const p = quad[i], e1 = norm(sub(quad[(i+1)%4], p)), e2 = norm(sub(quad[(i+3)%4], p));
      if (dot(cross(e1, e2), n) <= 0.05) convex = false;
      dev = Math.max(dev, Math.abs(Math.acos(Math.max(-1, Math.min(1, dot(e1, e2)))) - Math.PI/2));
    }
    if (!convex || dev > 1.35) continue;
    cand.push({ a: t, b: s, quad, score: (1 - planar) * 2 + dev / (Math.PI/2) });
  }
  cand.sort((x, y) => x.score - y.score);
  progress('Quad conversion: matching pairs', 0.45);
  const match = new Array(nt).fill(null), adj = Array.from({ length: nt }, () => []);
  for (const c of cand) {
    adj[c.a].push(c); adj[c.b].push(c);
    if (!match[c.a] && !match[c.b]) match[c.a] = match[c.b] = c;
  }
  // augmenting paths: free - (matched pair) - free becomes two quads
  const other = (c, t) => c.a === t ? c.b : c.a;
  for (let pass = 0; pass < 6; pass++) {
    let gained = 0;
    for (let t = 0; t < nt; t++) {
      if (match[t]) continue;
      const seen = new Set([t]);
      const search = (u, depth) => {
        for (const e of adj[u]) {
          const v = other(e, u);
          if (seen.has(v)) continue;
          seen.add(v);
          if (!match[v]) { match[u] = match[v] = e; return true; }
          if (depth < 12) {
            const m = match[v], w = other(m, v);
            if (seen.has(w)) continue;
            seen.add(w);
            if (search(w, depth + 1)) { match[u] = match[v] = e; return true; }
          }
        }
        return false;
      };
      if (search(t, 0)) gained++;
    }
    if (!gained) break;
  }
  // faces: list of {v:[vertex], src:[[tri,corner]]}; tris = triangulation along the old diagonal
  const faces = [], used = new Uint8Array(nt);
  let quads = 0;
  for (let t = 0; t < nt; t++) {
    if (used[t]) continue;
    const c = match[t];
    if (c) {
      used[c.a] = used[c.b] = 1; quads++;
      const corner = v => { for (const f of [c.a, c.b]) for (let k = 0; k < 3; k++) if (T[f*3+k] === v) return f*3+k; };
      faces.push({ v: c.quad, src: c.quad.map(corner) });
    } else { used[t] = 1; faces.push({ v: [T[t*3], T[t*3+1], T[t*3+2]], src: [t*3, t*3+1, t*3+2] }); }
  }
  return { faces, quads };
}

/* ---------------- messages ---------------- */
onmessage = async e => {
  const m = e.data;
  try {
    let result, transfer = [];
    if (m.cmd === 'splats') { SPL = m.splats; SAMPLER = null; result = true; }
    else if (m.cmd === 'construct') result = await construct(m.density);
    else if (m.cmd === 'unwrap') result = unwrap(m.P, m.T, m.W, m.H);
    else if (m.cmd === 'bakeInit') { SPL = m.splats; SAMPLER = buildSampler(SPL, m.voxel); result = true; }
    else if (m.cmd === 'bake') { result = bakeBand(m.job); transfer = [result.rgba.buffer]; if (result.height) transfer.push(result.height.buffer); }
    else if (m.cmd === 'finishHeight') { result = finishHeight(m.h, m.W, m.H, m.passes); transfer = [result.h.buffer]; }
    else if (m.cmd === 'dilate') { result = dilate(m.rgba, m.W, m.H, m.passes); transfer = [result.buffer]; }
    else if (m.cmd === 'quads') result = toQuads(m.P, m.T, m.chart);
    postMessage({ type: 'done', id: m.id, result }, transfer);
  } catch (err) {
    postMessage({ type: 'error', id: m.id, message: err.message || String(err) });
  }
};
