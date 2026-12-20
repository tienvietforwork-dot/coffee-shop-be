package com.coffeeshop.dto.response;

import com.coffeeshop.entity.TableArea;
import com.coffeeshop.entity.TableFloor;

import java.util.List;

/** Tầng kèm các khu vực của nó; {@code tables} = số bàn đang xếp vào tầng / khu vực. */
public record TableFloorResponse(Long id, String name, int sortOrder, int tables, List<Area> areas) {

    public record Area(Long id, Long floorId, String name, int sortOrder, int tables) {
        public static Area of(TableArea a, int tables) {
            return new Area(a.getId(), a.getFloor().getId(), a.getName(), a.getSortOrder(), tables);
        }
    }

    public static TableFloorResponse of(TableFloor f, int tables, List<Area> areas) {
        return new TableFloorResponse(f.getId(), f.getName(), f.getSortOrder(), tables, areas);
    }
}
