# SPDX-License-Identifier: GPL-3.0-only
# JCam 10.1 sharpness subset for Mira, 2026-12-14.
.class final Lcom/prismraw/camera/N7Sharpness$Selection;
.super Ljava/lang/Object;
.source "N7Sharpness.java"


# annotations
.annotation system Ldalvik/annotation/EnclosingClass;
    value = Lcom/prismraw/camera/N7Sharpness;
.end annotation

.annotation system Ldalvik/annotation/InnerClass;
    accessFlags = 0x18
    name = "Selection"
.end annotation


# instance fields
.field final cutoff:D

.field final indices:[I

.field final regions:I

.field final scores:[D


# direct methods
.method constructor <init>([I[DID)V
    .locals 0

    .line 133
    invoke-direct {p0}, Ljava/lang/Object;-><init>()V

    .line 134
    iput-object p1, p0, Lcom/prismraw/camera/N7Sharpness$Selection;->indices:[I

    .line 135
    iput-object p2, p0, Lcom/prismraw/camera/N7Sharpness$Selection;->scores:[D

    .line 136
    iput p3, p0, Lcom/prismraw/camera/N7Sharpness$Selection;->regions:I

    .line 137
    iput-wide p4, p0, Lcom/prismraw/camera/N7Sharpness$Selection;->cutoff:D

    .line 138
    return-void
.end method
