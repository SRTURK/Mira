# SPDX-License-Identifier: GPL-3.0-only
# JCam 10.1 sharpness subset for Mira, 2026-12-14.
.class final Lcom/prismraw/camera/N7Sharpness;
.super Ljava/lang/Object;
.source "N7Sharpness.java"


# annotations
.annotation system Ldalvik/annotation/MemberClasses;
    value = {
        Lcom/prismraw/camera/N7Sharpness$Selection;
    }
.end annotation


# static fields
.field private static final COLS:I = 0x4

.field private static final REGIONS:I = 0xc

.field private static final ROWS:I = 0x3


# direct methods
.method constructor <init>()V
    .locals 0

    .line 10
    invoke-direct {p0}, Ljava/lang/Object;-><init>()V

    return-void
.end method

.method static rank([[D)Lcom/prismraw/camera/N7Sharpness$Selection;
    .locals 19

    .line 26
    move-object/from16 v0, p0

    array-length v1, v0

    new-array v1, v1, [D

    .line 27
    array-length v2, v0

    const/4 v3, 0x2

    new-array v4, v3, [I

    const/4 v5, 0x1

    const/16 v6, 0xc

    aput v6, v4, v5

    const/4 v7, 0x0

    aput v2, v4, v7

    sget-object v2, Ljava/lang/Double;->TYPE:Ljava/lang/Class;

    invoke-static {v2, v4}, Ljava/lang/reflect/Array;->newInstance(Ljava/lang/Class;[I)Ljava/lang/Object;

    move-result-object v2

    check-cast v2, [[D

    .line 28
    nop

    .line 29
    move v4, v7

    move v11, v4

    :goto_0
    const/4 v8, 0x4

    const-wide/16 v9, 0x0

    if-ge v4, v6, :cond_5

    .line 30
    nop

    .line 31
    array-length v12, v0

    move v13, v7

    move v14, v13

    :goto_1
    if-ge v13, v12, :cond_1

    aget-object v15, v0, v13

    aget-wide v16, v15, v4

    invoke-static/range {v16 .. v17}, Ljava/lang/Double;->isFinite(D)Z

    move-result v16

    if-eqz v16, :cond_0

    add-int/lit8 v16, v14, 0x1

    aget-wide v17, v15, v4

    aput-wide v17, v1, v14

    move/from16 v14, v16

    :cond_0
    add-int/lit8 v13, v13, 0x1

    goto :goto_1

    .line 32
    :cond_1
    mul-int/lit8 v12, v14, 0x2

    array-length v13, v0

    if-ge v12, v13, :cond_2

    goto :goto_3

    .line 33
    :cond_2
    invoke-static {v1, v7, v14}, Ljava/util/Arrays;->sort([DII)V

    .line 34
    mul-int/lit8 v14, v14, 0x3

    div-int/2addr v14, v8

    aget-wide v12, v1, v14

    .line 35
    cmpl-double v8, v12, v9

    if-gtz v8, :cond_3

    goto :goto_3

    .line 36
    :cond_3
    move v8, v7

    :goto_2
    array-length v9, v0

    if-ge v8, v9, :cond_4

    aget-object v9, v2, v8

    aget-object v10, v0, v8

    aget-wide v14, v10, v4

    div-double/2addr v14, v12

    aput-wide v14, v9, v11

    add-int/lit8 v8, v8, 0x1

    goto :goto_2

    .line 37
    :cond_4
    add-int/lit8 v11, v11, 0x1

    .line 29
    :goto_3
    add-int/lit8 v4, v4, 0x1

    goto :goto_0

    .line 39
    :cond_5
    array-length v4, v0

    sub-int/2addr v4, v5

    div-int/2addr v4, v3

    .line 40
    nop

    .line 41
    array-length v6, v0

    new-array v6, v6, [D

    .line 42
    const-wide/high16 v12, 0x7ff8000000000000L    # Double.NaN

    invoke-static {v6, v12, v13}, Ljava/util/Arrays;->fill([DD)V

    .line 43
    nop

    .line 44
    if-lt v11, v8, :cond_c

    .line 45
    nop

    .line 46
    nop

    .line 47
    move v12, v7

    move v13, v12

    move-wide v14, v9

    :goto_4
    array-length v5, v0

    if-ge v12, v5, :cond_7

    .line 48
    aget-object v5, v2, v12

    invoke-static {v5, v7, v11}, Ljava/util/Arrays;->sort([DII)V

    .line 49
    aget-object v5, v2, v12

    div-int/lit8 v17, v11, 0x2

    aget-wide v9, v5, v17

    .line 50
    invoke-static {v9, v10}, Ljava/lang/Double;->isFinite(D)Z

    move-result v5

    if-eqz v5, :cond_6

    .line 51
    aput-wide v9, v6, v12

    .line 52
    add-int/lit8 v5, v13, 0x1

    aput-wide v9, v1, v13

    .line 53
    invoke-static {v14, v15, v9, v10}, Ljava/lang/Math;->max(DD)D

    move-result-wide v14

    move v13, v5

    .line 47
    :cond_6
    add-int/lit8 v12, v12, 0x1

    const/4 v5, 0x1

    const-wide/16 v9, 0x0

    goto :goto_4

    .line 56
    :cond_7
    if-lt v13, v8, :cond_8

    mul-int/lit8 v2, v13, 0x2

    array-length v5, v0

    if-lt v2, v5, :cond_8

    .line 57
    invoke-static {v1, v7, v13}, Ljava/util/Arrays;->sort([DII)V

    .line 60
    div-int/2addr v13, v3

    aget-wide v1, v1, v13

    const-wide/high16 v8, 0x3fe0000000000000L    # 0.5

    mul-double v9, v1, v8

    goto :goto_5

    .line 62
    :cond_8
    const-wide/16 v9, 0x0

    :goto_5
    const-wide v1, 0x3feccccccccccccdL    # 0.9

    mul-double/2addr v14, v1

    .line 63
    move v2, v4

    move v1, v7

    :goto_6
    array-length v3, v0

    if-ge v1, v3, :cond_b

    .line 64
    aget-wide v12, v6, v1

    cmpl-double v3, v12, v14

    if-ltz v3, :cond_a

    aget-wide v12, v6, v2

    cmpl-double v3, v12, v14

    if-ltz v3, :cond_9

    sub-int v3, v1, v4

    .line 66
    invoke-static {v3}, Ljava/lang/Math;->abs(I)I

    move-result v3

    sub-int v5, v2, v4

    invoke-static {v5}, Ljava/lang/Math;->abs(I)I

    move-result v5

    if-ge v3, v5, :cond_a

    :cond_9
    move v2, v1

    .line 63
    :cond_a
    add-int/lit8 v1, v1, 0x1

    goto :goto_6

    :cond_b
    move v4, v2

    move-wide v12, v9

    goto :goto_7

    .line 44
    :cond_c
    const-wide/16 v12, 0x0

    .line 69
    :goto_7
    array-length v1, v0

    new-array v1, v1, [I

    .line 70
    nop

    .line 71
    aput v4, v1, v7

    .line 72
    const/4 v5, 0x1

    :goto_8
    array-length v2, v0

    if-ge v7, v2, :cond_e

    .line 73
    if-eq v7, v4, :cond_d

    aget-wide v2, v6, v7

    cmpg-double v2, v2, v12

    if-ltz v2, :cond_d

    add-int/lit8 v2, v5, 0x1

    aput v7, v1, v5

    move v5, v2

    .line 72
    :cond_d
    add-int/lit8 v7, v7, 0x1

    goto :goto_8

    .line 75
    :cond_e
    new-instance v0, Lcom/prismraw/camera/N7Sharpness$Selection;

    invoke-static {v1, v5}, Ljava/util/Arrays;->copyOf([II)[I

    move-result-object v9

    move-object v8, v0

    move-object v10, v6

    invoke-direct/range {v8 .. v13}, Lcom/prismraw/camera/N7Sharpness$Selection;-><init>([I[DID)V

    return-object v0
.end method

.method private static sample(Ljava/nio/ByteBuffer;ZIII)I
    .locals 0

    .line 120
    if-nez p1, :cond_0

    .line 121
    mul-int/2addr p4, p2

    mul-int/lit8 p3, p3, 0x2

    add-int/2addr p4, p3

    .line 122
    invoke-virtual {p0, p4}, Ljava/nio/ByteBuffer;->get(I)B

    move-result p1

    and-int/lit16 p1, p1, 0xff

    add-int/lit8 p4, p4, 0x1

    invoke-virtual {p0, p4}, Ljava/nio/ByteBuffer;->get(I)B

    move-result p0

    and-int/lit16 p0, p0, 0xff

    shl-int/lit8 p0, p0, 0x8

    or-int/2addr p0, p1

    return p0

    .line 124
    :cond_0
    mul-int/2addr p4, p2

    div-int/lit8 p1, p3, 0x4

    mul-int/lit8 p1, p1, 0x5

    add-int/2addr p4, p1

    and-int/lit8 p1, p3, 0x3

    .line 125
    add-int p2, p4, p1

    invoke-virtual {p0, p2}, Ljava/nio/ByteBuffer;->get(I)B

    move-result p2

    and-int/lit16 p2, p2, 0xff

    shl-int/lit8 p2, p2, 0x2

    add-int/lit8 p4, p4, 0x4

    invoke-virtual {p0, p4}, Ljava/nio/ByteBuffer;->get(I)B

    move-result p0

    and-int/lit16 p0, p0, 0xff

    mul-int/lit8 p1, p1, 0x2

    shr-int/2addr p0, p1

    and-int/lit8 p0, p0, 0x3

    or-int/2addr p0, p2

    return p0
.end method

.method private static score(Lcom/prismraw/camera/JsrSfBurst$Frame;Ljava/lang/Integer;Ljava/lang/Integer;[D)V
    .locals 33
    .annotation system Ldalvik/annotation/Throws;
        value = {
            Ljava/io/IOException;
        }
    .end annotation

    .line 80
    move-object/from16 v0, p0

    move-object/from16 v1, p3

    const-wide/high16 v2, 0x7ff8000000000000L    # Double.NaN

    invoke-static {v1, v2, v3}, Ljava/util/Arrays;->fill([DD)V

    .line 81
    if-eqz p1, :cond_d

    invoke-virtual/range {p1 .. p1}, Ljava/lang/Integer;->intValue()I

    move-result v2

    if-ltz v2, :cond_d

    invoke-virtual/range {p1 .. p1}, Ljava/lang/Integer;->intValue()I

    move-result v2

    const/4 v3, 0x3

    if-gt v2, v3, :cond_d

    if-eqz p2, :cond_d

    invoke-virtual/range {p2 .. p2}, Ljava/lang/Integer;->intValue()I

    move-result v2

    if-gtz v2, :cond_0

    goto/16 :goto_a

    .line 82
    :cond_0
    invoke-virtual/range {p0 .. p0}, Lcom/prismraw/camera/JsrSfBurst$Frame;->packed()Ljava/nio/ByteBuffer;

    move-result-object v2

    .line 83
    iget v4, v0, Lcom/prismraw/camera/JsrSfBurst$Frame;->format:I

    const/16 v5, 0x25

    const/4 v7, 0x1

    if-ne v4, v5, :cond_1

    move v4, v7

    goto :goto_0

    :cond_1
    const/4 v4, 0x0

    .line 84
    :goto_0
    const/4 v5, 0x2

    const/4 v8, 0x4

    iget v9, v0, Lcom/prismraw/camera/JsrSfBurst$Frame;->width:I

    if-eqz v4, :cond_2

    div-int/2addr v9, v8

    mul-int/lit8 v9, v9, 0x5

    goto :goto_1

    :cond_2
    mul-int/2addr v9, v5

    .line 85
    :goto_1
    invoke-virtual/range {p1 .. p1}, Ljava/lang/Integer;->intValue()I

    move-result v10

    if-eqz v10, :cond_4

    .line 86
    invoke-virtual/range {p1 .. p1}, Ljava/lang/Integer;->intValue()I

    move-result v10

    if-ne v10, v3, :cond_3

    goto :goto_2

    :cond_3
    const/4 v7, 0x0

    goto :goto_3

    :cond_4
    :goto_2
    nop

    .line 87
    :goto_3
    const/4 v10, 0x0

    :goto_4
    if-ge v10, v3, :cond_c

    const/4 v11, 0x0

    :goto_5
    if-ge v11, v8, :cond_b

    .line 88
    iget v12, v0, Lcom/prismraw/camera/JsrSfBurst$Frame;->width:I

    mul-int/2addr v12, v11

    div-int/2addr v12, v8

    add-int/lit8 v12, v12, 0x8

    and-int/lit8 v12, v12, -0x2

    .line 89
    iget v13, v0, Lcom/prismraw/camera/JsrSfBurst$Frame;->height:I

    mul-int/2addr v13, v10

    div-int/2addr v13, v3

    add-int/lit8 v13, v13, 0x8

    and-int/lit8 v13, v13, -0x2

    .line 90
    iget v14, v0, Lcom/prismraw/camera/JsrSfBurst$Frame;->width:I

    add-int/lit8 v15, v11, 0x1

    mul-int/2addr v14, v15

    div-int/2addr v14, v8

    add-int/lit8 v14, v14, -0x8

    .line 91
    iget v6, v0, Lcom/prismraw/camera/JsrSfBurst$Frame;->height:I

    add-int/lit8 v16, v10, 0x1

    mul-int v6, v6, v16

    div-int/2addr v6, v3

    add-int/lit8 v6, v6, -0x8

    .line 92
    nop

    .line 93
    nop

    .line 94
    move/from16 v17, v4

    const/4 v8, 0x0

    const-wide/16 v18, 0x0

    const-wide/16 v20, 0x0

    :goto_6
    if-ge v13, v6, :cond_9

    add-int v22, v12, v7

    move/from16 v3, v22

    :goto_7
    if-ge v3, v14, :cond_8

    .line 95
    const/4 v4, 0x0

    :goto_8
    if-ge v4, v5, :cond_7

    .line 96
    rsub-int/lit8 v23, v4, 0x1

    .line 97
    mul-int/lit8 v24, v23, 0x6

    sub-int v5, v3, v24

    mul-int/lit8 v26, v4, 0x6

    sub-int v0, v13, v26

    move/from16 p1, v6

    move/from16 v6, v17

    move/from16 v17, v7

    invoke-static {v2, v6, v9, v5, v0}, Lcom/prismraw/camera/N7Sharpness;->sample(Ljava/nio/ByteBuffer;ZIII)I

    move-result v7

    .line 98
    move/from16 v27, v12

    add-int v12, v3, v24

    move/from16 v24, v14

    add-int v14, v13, v26

    move/from16 v26, v15

    invoke-static {v2, v6, v9, v12, v14}, Lcom/prismraw/camera/N7Sharpness;->sample(Ljava/nio/ByteBuffer;ZIII)I

    move-result v15

    .line 99
    mul-int/lit8 v28, v4, 0x2

    add-int v5, v5, v28

    const/16 v25, 0x2

    mul-int/lit8 v23, v23, 0x2

    add-int v0, v0, v23

    invoke-static {v2, v6, v9, v5, v0}, Lcom/prismraw/camera/N7Sharpness;->sample(Ljava/nio/ByteBuffer;ZIII)I

    move-result v0

    .line 100
    add-int v12, v12, v28

    add-int v14, v14, v23

    invoke-static {v2, v6, v9, v12, v14}, Lcom/prismraw/camera/N7Sharpness;->sample(Ljava/nio/ByteBuffer;ZIII)I

    move-result v5

    .line 101
    invoke-static {v7, v15}, Ljava/lang/Math;->max(II)I

    move-result v12

    invoke-static {v0, v5}, Ljava/lang/Math;->max(II)I

    move-result v14

    invoke-static {v12, v14}, Ljava/lang/Math;->max(II)I

    move-result v12

    move v14, v11

    int-to-double v11, v12

    invoke-virtual/range {p2 .. p2}, Ljava/lang/Integer;->intValue()I

    move-result v1

    move-object/from16 v29, v2

    int-to-double v1, v1

    const-wide v30, 0x3fef5c28f5c28f5cL    # 0.98

    mul-double v1, v1, v30

    cmpl-double v1, v11, v1

    if-ltz v1, :cond_5

    move v15, v6

    move/from16 v28, v9

    move/from16 v32, v10

    move-object/from16 v23, v29

    move/from16 v29, v14

    goto :goto_9

    .line 102
    :cond_5
    sub-int/2addr v15, v7

    int-to-double v1, v15

    sub-int/2addr v5, v0

    int-to-double v11, v5

    mul-double/2addr v1, v11

    .line 103
    sub-int v0, v3, v23

    sub-int v5, v13, v28

    move-object/from16 v7, v29

    invoke-static {v7, v6, v9, v0, v5}, Lcom/prismraw/camera/N7Sharpness;->sample(Ljava/nio/ByteBuffer;ZIII)I

    move-result v11

    .line 104
    add-int v12, v3, v23

    add-int v15, v13, v28

    move/from16 v29, v14

    invoke-static {v7, v6, v9, v12, v15}, Lcom/prismraw/camera/N7Sharpness;->sample(Ljava/nio/ByteBuffer;ZIII)I

    move-result v14

    .line 105
    add-int v0, v0, v28

    add-int v5, v5, v23

    invoke-static {v7, v6, v9, v0, v5}, Lcom/prismraw/camera/N7Sharpness;->sample(Ljava/nio/ByteBuffer;ZIII)I

    move-result v0

    .line 106
    add-int v12, v12, v28

    add-int v15, v15, v23

    invoke-static {v7, v6, v9, v12, v15}, Lcom/prismraw/camera/N7Sharpness;->sample(Ljava/nio/ByteBuffer;ZIII)I

    move-result v5

    .line 107
    invoke-static {v11, v14}, Ljava/lang/Math;->max(II)I

    move-result v12

    invoke-static {v0, v5}, Ljava/lang/Math;->max(II)I

    move-result v15

    invoke-static {v12, v15}, Ljava/lang/Math;->max(II)I

    move-result v12

    move v15, v6

    move-object/from16 v23, v7

    int-to-double v6, v12

    invoke-virtual/range {p2 .. p2}, Ljava/lang/Integer;->intValue()I

    move-result v12

    move/from16 v28, v9

    move/from16 v32, v10

    int-to-double v9, v12

    mul-double v9, v9, v30

    cmpl-double v6, v6, v9

    if-ltz v6, :cond_6

    goto :goto_9

    .line 108
    :cond_6
    add-double v18, v18, v1

    .line 109
    sub-int/2addr v14, v11

    int-to-double v1, v14

    sub-int/2addr v5, v0

    int-to-double v5, v5

    mul-double/2addr v1, v5

    add-double v20, v20, v1

    .line 110
    add-int/lit8 v8, v8, 0x1

    .line 95
    :goto_9
    add-int/lit8 v4, v4, 0x1

    move-object/from16 v0, p0

    move/from16 v6, p1

    move-object/from16 v1, p3

    move/from16 v7, v17

    move-object/from16 v2, v23

    move/from16 v14, v24

    move/from16 v5, v25

    move/from16 v12, v27

    move/from16 v9, v28

    move/from16 v11, v29

    move/from16 v10, v32

    move/from16 v17, v15

    move/from16 v15, v26

    goto/16 :goto_8

    .line 94
    :cond_7
    move-object/from16 v23, v2

    move/from16 v25, v5

    move/from16 p1, v6

    move/from16 v28, v9

    move/from16 v32, v10

    move/from16 v29, v11

    move/from16 v27, v12

    move/from16 v24, v14

    move/from16 v26, v15

    move/from16 v15, v17

    move/from16 v17, v7

    add-int/lit8 v3, v3, 0xc

    move-object/from16 v0, p0

    move-object/from16 v1, p3

    move/from16 v17, v15

    move/from16 v15, v26

    goto/16 :goto_7

    :cond_8
    move-object/from16 v23, v2

    move/from16 v25, v5

    move/from16 p1, v6

    move/from16 v28, v9

    move/from16 v32, v10

    move/from16 v29, v11

    move/from16 v27, v12

    move/from16 v24, v14

    move/from16 v26, v15

    move/from16 v15, v17

    move/from16 v17, v7

    add-int/lit8 v13, v13, 0xc

    move-object/from16 v0, p0

    move-object/from16 v1, p3

    move/from16 v17, v15

    move/from16 v15, v26

    goto/16 :goto_6

    .line 114
    :cond_9
    move-object/from16 v23, v2

    move/from16 v25, v5

    move/from16 v28, v9

    move/from16 v32, v10

    move/from16 v29, v11

    move/from16 v26, v15

    move/from16 v15, v17

    move/from16 v17, v7

    const/16 v0, 0x20

    if-lt v8, v0, :cond_a

    int-to-double v0, v8

    invoke-virtual/range {p2 .. p2}, Ljava/lang/Integer;->intValue()I

    move-result v2

    int-to-double v2, v2

    const-wide v4, 0x3f689374bc6a7efaL    # 0.003

    mul-double/2addr v2, v4

    const-wide/high16 v4, 0x4000000000000000L    # 2.0

    invoke-static {v2, v3, v4, v5}, Ljava/lang/Math;->pow(DD)D

    move-result-wide v2

    mul-double/2addr v0, v2

    cmpl-double v0, v18, v0

    if-lez v0, :cond_a

    .line 115
    mul-int/lit8 v10, v32, 0x4

    add-int v10, v10, v29

    move-wide/from16 v3, v20

    const-wide/16 v0, 0x0

    invoke-static {v0, v1, v3, v4}, Ljava/lang/Math;->max(DD)D

    move-result-wide v0

    div-double v0, v0, v18

    aput-wide v0, p3, v10

    .line 87
    :cond_a
    move-object/from16 v0, p0

    move-object/from16 v1, p3

    move v4, v15

    move/from16 v7, v17

    move-object/from16 v2, v23

    move/from16 v5, v25

    move/from16 v11, v26

    move/from16 v9, v28

    move/from16 v10, v32

    const/4 v3, 0x3

    const/4 v8, 0x4

    goto/16 :goto_5

    :cond_b
    move-object/from16 v23, v2

    move v15, v4

    move/from16 v25, v5

    move/from16 v17, v7

    move/from16 v28, v9

    move/from16 v32, v10

    add-int/lit8 v10, v32, 0x1

    move-object/from16 v0, p0

    move-object/from16 v1, p3

    const/4 v3, 0x3

    const/4 v8, 0x4

    goto/16 :goto_4

    .line 117
    :cond_c
    return-void

    .line 81
    :cond_d
    :goto_a
    return-void
.end method
